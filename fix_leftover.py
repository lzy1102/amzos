#!/usr/bin/env python3
"""Clean up leftover brackets from versions_with_info removal in media/Android.bp."""
import re

fp = '/root/aosp/frameworks/base/media/Android.bp'
with open(fp) as f:
    content = f.read()

# The issue: after removing versions_with_info, there are leftover closing brackets:
#     },        <- end of backend
#         },    <- leftover
#     ],        <- leftover
# }             <- end of aidl_interface
#
# Fix: remove the leftover lines between "    }," (end of backend) and "}" (end of module)
# Pattern: "    },\n        },\n    ],\n}" -> "    },\n}"

# This pattern appears for both audio.common.types and soundtrigger.types
# The leftover is: "        },\n    ],\n" after the backend closing "    },"

before = content

# Fix pattern 1: audio.common.types (with imports section that was also affected)
# After backend close: "    },\n        },\n    ],\n}"
content = content.replace("    },\n        },\n    ],\n}", "    },\n}")

# Also check for other leftover patterns from the soundtrigger.types imports removal
# The soundtrigger.types had: imports: ["android.media.audio.common.types-V1"],
# which should still be there (we didn't remove imports)

# Let's also check for any double blank lines or other artifacts
while "\n\n\n" in content:
    content = content.replace("\n\n\n", "\n\n")

if content != before:
    with open(fp, 'w') as f:
        f.write(content)
    print("OK: cleaned up leftover brackets")
else:
    print("No changes made - checking for other patterns...")
    # Show lines around the issue
    lines = content.split('\n')
    for i, line in enumerate(lines):
        if '],' in line and i + 1 < len(lines) and lines[i + 1].strip() == '}':
            print("  Line {}: '{}'".format(i + 1, line))
            print("  Line {}: '{}'".format(i + 2, lines[i + 1]))

# Verify the file parses by checking for obvious syntax issues
brace_count = 0
bracket_count = 0
for char in content:
    if char == '{':
        brace_count += 1
    elif char == '}':
        brace_count -= 1
    elif char == '[':
        bracket_count += 1
    elif char == ']':
        bracket_count -= 1
print("Brace balance: {} (should be 0)".format(brace_count))
print("Bracket balance: {} (should be 0)".format(bracket_count))
