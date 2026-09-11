#!/bin/bash
set -e
LOG=/root/swap_rust.log
log(){ echo "$(date +%T) $*" >> $LOG; }
pkill -f "[s]parse-checkout" || true
sleep 2
cd /root/aosp/prebuilts
log "moving broken rust aside"
rm -rf rust_broken
mv rust rust_broken
mkdir rust
log "untarring"
tar -xzf /root/rust_archive.tar.gz -C rust >> $LOG 2>&1
log "files: $(find rust -type f | wc -l)"
sed -n "40p" rust/Android.bp
log "SWAP-DONE"
