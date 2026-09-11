#!/bin/bash
# Iteratively relax min_sdk_version to 29 for modules soong suggests, then rebuild.
true
cd /root/aosp
export ALLOW_MISSING_DEPENDENCIES=true DISABLE_DEXPREOPT_CHECK=true WITH_DEXPREOPT=false
source build/envsetup.sh >/dev/null 2>&1
lunch aosp_x86_64-ap2a-userdebug >/dev/null 2>&1

for i in $(seq 1 12); do
  echo "=== ITER $i ==="
  m com.android.permission -j8 > /root/test_permission.log 2>&1
  if grep -q 'build completed successfully' /root/test_permission.log; then
    echo SUCCESS; break
  fi
  # collect suggested module names
  MODS=$(grep -oP "Consider adding 'min_sdk_version: .29.' to \"\K[^\"]+" /root/test_permission.log | sort -u)
  if [ -z "$MODS" ]; then echo 'NO SUGGESTIONS LEFT'; tail -20 /root/test_permission.log; break; fi
  echo "$MODS" | tee /root/permission_mods.txt
  python3 - "$MODS" <<'PYEOF'
import sys,re,subprocess
mods=sys.argv[1].split()
roots=['packages/modules/Permission','frameworks/base','packages/modules/ConfigInfrastructure']
for mod in mods:
    hit=None
    r=subprocess.run(['grep','-rl','--include=Android.bp',f'name: "{mod}"']+roots,capture_output=True,text=True)
    files=[f for f in r.stdout.splitlines() if f]
    if not files:
        print(f'SKIP {mod}: bp not found'); continue
    p=files[0]; s=open(p).read()
    pat=re.compile(r'(name: "'+re.escape(mod)+r'",\n(?:[^\n]*\n){0,10}?)(    min_sdk_version: )"30",')
    s2,n=pat.subn(r'\g<1>\g<2>"29",',s)
    if n:
        open(p,'w').write(s2); print(f'RELAXED {mod} in {p}')
        continue
    pat2=re.compile(r'(name: "'+re.escape(mod)+r'",\n(    sdk_version: "[a-z_]+",\n))')
    s2,n2=pat2.subn(r'\1    min_sdk_version: "29",\n',s)
    if n2:
        open(p,'w').write(s2); print(f'ADDED min_sdk 29 to {mod} in {p}')
    else:
        print(f'MANUAL {mod} in {p}')
PYEOF
done
