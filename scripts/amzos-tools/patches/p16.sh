#!/bin/bash
set -e
F=/root/aosp/frameworks/base/services/core/java/com/android/server/spoof/KeystoreSpoofHook.java
python3 - "$F" <<'PYEOF'
import sys
p = sys.argv[1]
s = open(p).read()
assert "import javax.crypto.SecretKeySpec;" in s, "import line missing"
s = s.replace("import javax.crypto.SecretKeySpec;\n", "", 1)
c1 = s.count('new SecretKeySpec(encoded, "AES")')
c2 = s.count('new SecretKeySpec(encoded, "HmacSHA" + (bits * 8))')
assert c1 == 1 and c2 == 1, "calls c1=%d c2=%d" % (c1, c2)
s = s.replace('new SecretKeySpec(encoded, "AES")', 'newSecretKeySpec(encoded, "AES")')
s = s.replace('new SecretKeySpec(encoded, "HmacSHA" + (bits * 8))', 'newSecretKeySpec(encoded, "HmacSHA" + (bits * 8))')
anchor = "    private static Key buildKey("
assert anchor in s, "anchor missing"
helper = (
    "    // javax.crypto 不在 services.core 编译 classpath；运行时经反射加载。\n"
    "    private static Key newSecretKeySpec(byte[] encoded, String algo) {\n"
    "        try {\n"
    "            java.lang.reflect.Constructor<?> ctor = Class\n"
    "                .forName(\"javax.crypto.spec.SecretKeySpec\")\n"
    "                .getConstructor(byte[].class, String.class);\n"
    "            return (Key) ctor.newInstance(encoded, algo);\n"
    "        } catch (RuntimeException re) {\n"
    "            throw re;\n"
    "        } catch (Exception e) {\n"
    "            throw new RuntimeException(e);\n"
    "        }\n"
    "    }\n\n"
)
s = s.replace(anchor, helper + anchor, 1)
open(p, "w").write(s)
print("PATCHED OK")
PYEOF
grep -c "SecretKeySpec" "$F"
grep -n "newSecretKeySpec" "$F" | head -4
cd /root/aosp
systemctl stop aospr20 2>/dev/null || true
systemctl reset-failed aospr20 2>/dev/null || true
pkill -9 -f "[s]oong_ui" 2>/dev/null || true
sleep 1
rm -f out/.lock
systemd-run --collect --unit=aospr21 --setenv=PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin bash /root/auto_build_loop.sh
sleep 5
echo "svc=$(systemctl is-active aospr21 2>/dev/null)"
date "+%T"
