#!/bin/bash
# Sync AOSP build tool repositories (shallow clones)
# Runs repos sequentially with retries to avoid HTTP 429 rate-limiting.

AOSP_ROOT="/root/aosp"
TAG="refs/tags/android-14.0.0_r73"
MIRROR="https://mirrors.ustc.edu.cn/aosp"

# Array of "local_path|remote_url_path"
REPOS=(
    "external/turbine|platform/external/turbine"
    "external/kotlinc|platform/external/kotlinc"
    "external/ow2-asm|platform/external/ow2-asm"
    "external/desugar|platform/external/desugar"
    "external/javapoet|platform/external/javapoet"
    "external/javassist|platform/external/javassist"
    "external/jsr305|platform/external/jsr305"
    "external/guice|platform/external/guice"
    "external/dagger2|platform/external/dagger2"
    "external/owasp/java-encoder|platform/external/owasp/java-encoder"
)

RESULTS_DIR="/tmp/sync_results"
mkdir -p "$RESULTS_DIR"

sync_repo() {
    local repo_path="$1"
    local remote_url_path="$2"
    local full_path="${AOSP_ROOT}/${repo_path}"
    local remote_url="${MIRROR}/${remote_url_path}"
    local safe_name
    safe_name=$(echo "$repo_path" | tr '/' '_')
    local result_file="${RESULTS_DIR}/${safe_name}.txt"

    cd "$AOSP_ROOT" || { echo "FAIL: $repo_path (cannot cd aosp root)" > "$result_file"; return 1; }

    # Create directory if it doesn't exist
    if [ ! -d "$full_path" ]; then
        mkdir -p "$full_path" || { echo "FAIL: $repo_path (mkdir)" > "$result_file"; return 1; }
    fi

    cd "$full_path" || { echo "FAIL: $repo_path (cannot cd repo)" > "$result_file"; return 1; }

    # Skip if already synced (HEAD has files checked out)
    local tree_count
    tree_count=$(git ls-tree --name-only HEAD 2>/dev/null | wc -l)
    if [ "$tree_count" -gt 0 ] 2>/dev/null; then
        echo "SKIP: $repo_path (already synced, $(git rev-parse --short HEAD))" > "$result_file"
        return 0
    fi

    # Init git if .git doesn't exist
    if [ ! -d ".git" ]; then
        git init >/dev/null 2>&1 || { echo "FAIL: $repo_path (git init)" > "$result_file"; return 1; }
    fi

    # Add remote if not present, or update URL to ensure correctness
    if git remote | grep -q "^aosp$"; then
        git remote set-url aosp "$remote_url"
    else
        git remote add aosp "$remote_url" || { echo "FAIL: $repo_path (remote add)" > "$result_file"; return 1; }
    fi

    # Fetch with depth 1, with retries (mirror may rate-limit with HTTP 429)
    local attempt=0
    local max_attempts=6
    while [ "$attempt" -lt "$max_attempts" ]; do
        attempt=$((attempt + 1))
        if git fetch --depth 1 aosp "$TAG" >/dev/null 2>&1; then
            if git checkout FETCH_HEAD >/dev/null 2>&1; then
                echo "OK: $repo_path" > "$result_file"
                return 0
            else
                echo "FAIL: $repo_path (checkout)" > "$result_file"
                return 1
            fi
        fi
        # fetch failed; wait before retrying (backoff: 15s, 30s, 45s, 60s, 75s, 90s)
        local wait_s=$((attempt * 15))
        echo "  retry $attempt/$max_attempts for $repo_path in ${wait_s}s..." >&2
        sleep "$wait_s"
    done
    echo "FAIL: $repo_path (fetch after $max_attempts attempts)" > "$result_file"
    return 1
}

# Run repos sequentially with a small delay between each to avoid rate-limiting.
for entry in "${REPOS[@]}"; do
    repo_path="${entry%%|*}"
    remote_url_path="${entry##*|}"
    sync_repo "$repo_path" "$remote_url_path"
    sleep 3
done

# Print results
echo "========================================="
echo "Sync Results"
echo "========================================="
for entry in "${REPOS[@]}"; do
    repo_path="${entry%%|*}"
    safe_name=$(echo "$repo_path" | tr '/' '_')
    result_file="${RESULTS_DIR}/${safe_name}.txt"
    if [ -f "$result_file" ]; then
        cat "$result_file"
    else
        echo "FAIL: $repo_path (no result)"
    fi
done
echo "========================================="
