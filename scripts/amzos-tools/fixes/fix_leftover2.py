#!/usr/bin/env python3
"""Fix remaining leftover brackets in soundtrigger.types block."""

fp = '/root/aosp/frameworks/base/media/Android.bp'
with open(fp) as f:
    content = f.read()

# The soundtrigger.types block has this pattern at the end:
#     imports: [
#         "android.media.audio.common.types-V1",
#     ],
#         },
#     ],
# }
#
# Should be:
#     imports: [
#         "android.media.audio.common.types-V1",
#     ],
# }

old = '    ],\n        },\n    ],\n}'
new = '    ],\n}'

if old in content:
    count = content.count(old)
    content = content.replace(old, new)
    with open(fp, 'w') as f:
        f.write(content)
    print("OK: removed {} leftover bracket(s)".format(count))
else:
    print("Pattern not found")

# Verify balance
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
