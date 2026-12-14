#!/usr/bin/env bash
# Run only on a fresh CI emulator, using invented podcasts.
set -euo pipefail
app=nl.sandergrootendorst.lightpod
[[ "$(adb shell getprop ro.kernel.qemu | tr -d '\r')" = 1 ]]
adb shell wm size 1080x1920
adb shell wm density 420
adb install -r app/build/outputs/apk/debug/*.apk
adb shell am start -W -n "$app/.MainActivity"
sleep 3
adb shell am force-stop "$app"
adb exec-out run-as "$app" cat databases/Lightpod.sqlite > /tmp/lightpod-demo.sqlite
if adb shell run-as "$app" test -s databases/Lightpod.sqlite-wal; then
    adb exec-out run-as "$app" cat databases/Lightpod.sqlite-wal > /tmp/lightpod-demo.sqlite-wal
fi
python3 - <<'PY'
import sqlite3,json,time
db=sqlite3.connect('/tmp/lightpod-demo.sqlite')
for index,(show,titles) in enumerate([
    ('Field Notes',['Listening to the dawn chorus','A walk along the dunes']),
    ('Small Hours',['How a city wakes up','The last ferry home']),
]):
    feed=f'https://example.invalid/{index}/feed'
    db.execute('INSERT INTO podcasts VALUES (?,?)',(feed,show))
    for n,title in enumerate(titles):
        now=int(time.time())-(index+2*n)*86400
        audio=f'https://example.invalid/{index}/{n}.mp3'
        item=json.dumps(dict(title=title,show=show,url=audio,feedURL=feed,published=now*1000))
        db.execute('INSERT INTO episodes VALUES (?,?,?,?,?,?)',(feed,audio,None,now,now+2592000,item))
        if n==0: db.execute("INSERT INTO collection_items(collection,audio,payload) VALUES ('playlist',?,?)",(audio,item))
db.commit()
db.execute('PRAGMA wal_checkpoint(TRUNCATE)')
db.close()
PY
adb shell run-as "$app" rm -f databases/Lightpod.sqlite-wal databases/Lightpod.sqlite-shm
adb shell -T run-as "$app" tee databases/Lightpod.sqlite < /tmp/lightpod-demo.sqlite > /dev/null
adb shell am start -W -n "$app/.MainActivity"
mkdir -p store/screenshots
sleep 3
adb exec-out screencap -p > store/screenshots/episodes.png
adb shell input tap 540 125
sleep 1
adb exec-out screencap -p > store/screenshots/podcasts.png
adb shell input tap 900 125
sleep 1
adb exec-out screencap -p > store/screenshots/playlist.png
