# Measuring Lightpod playback on iPhone

Record the build, iPhone, iOS version, battery health, network, audio output, volume and Low Power Mode. Use the same episode, starting position and settings across runs.

## Playback latency

Use a clip with an audible onset at time zero. Measure downloads and streams separately. Film the tap and record the iPhone speaker with the same external camera or recorder. Count from first touch to first audible sample. Record at least ten starts per condition, separate cold launches from warm starts and report the median and range.

For diagnosis, record the app with Instruments and inspect the Lightpod Playback signpost “Play to player start”. For an episode-row tap the interval starts in the button action, before queue preparation or persistence. It also covers mini-player resume and automatic transitions; record these separately. Its Source field distinguishes a known download from a stream. Count intervals ending in “playing” separately from failed or cancelled starts. This interval ends at AVPlayer's playing transition. Speaker and Bluetooth output latency require the external recording.

## Locked-screen battery use

Use the same unplugged physical iPhone and an episode longer than one hour. Start at comparable battery levels and temperature. Play for 60 minutes with the screen locked. Record starting and ending battery percentage and elapsed playing time. Do separate runs for a local download and Wi-Fi streaming. Keep the network and audio route the same between runs. Alternate run order over at least three repetitions. Report percentage-point change per hour and range. For a comparison with Apple Podcasts, repeat with the same feed, audio file and settings. Small changes may be below the resolution of the battery percentage indicator.

## Playback recovery

- Start the middle episode of a playlist, pause, terminate, relaunch and resume from the mini player. The next episode should follow the current playlist order. Repeat for Recent Episodes, Downloads, a followed show and an unfollowed RSS feed.
- Interrupt a long stream after playback has begun and allow its buffer to drain. Check Retry on the player, restore connectivity and tap it. Compare the resumed position with the last audible position.
- With a fully downloaded episode, relaunch in airplane mode, play, seek, lock the screen and resume.

## Build 17 simulator observations

On the iPhone 18 Pro simulator, two manual localhost stream starts reached AVPlayer’s playing state in 173 and 170 ms. Two local starts took 31 and 22 ms. A separate automatic transition to a streamed episode took 68 ms. These are individual smoke-test observations, not physical-device audio or energy measurements.

After a pause and process termination, resuming from the mini player advanced to the next playlist item at the natural end. A downloaded episode played while the fixture server rejected traffic, with zero new requests to that server. Cutting a running stream and returning HTTP 503 for new requests exposed Retry within about 15 seconds. After service returned, playback resumed on the same episode and the slider advanced from roughly 0:04 to 0:08.

## TestFlight regression check

Run `Scripts/archive-testflight.sh -archivePath /path/to/Lightpod.xcarchive` to run the local queue and playback regressions before creating an iOS archive. A failed test stops this command before archiving. To run the checks alone, use `Scripts/check-ios-regressions.sh`. The checks use temporary, silent audio fixtures and a separate SQLite library on the Mac.
