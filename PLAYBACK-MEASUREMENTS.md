# Measuring Lightpod playback on iPhone

Record the build, iPhone, iOS version, battery health, network, audio output, volume and Low Power Mode. Use the same episode, starting position and settings across runs.

## Playback latency

Use a clip with an audible onset at time zero. Measure downloads and streams separately. Film the tap and record the iPhone speaker with the same external camera or recorder. Count from first touch to first audible sample. Record at least ten starts per condition, separate cold launches from warm starts and report the median and range.

For diagnosis, record the app with Instruments and inspect the Lightpod Playback signpost “Play to player start”. Its Source field distinguishes stream and download. Count intervals ending in “playing” separately from failed or cancelled starts. This interval ends at AVPlayer's playing transition. Speaker and Bluetooth output latency require the external recording.

## Locked-screen battery use

Use the same unplugged physical iPhone and an episode longer than one hour. Start at comparable battery levels and temperature. Play for 60 minutes with the screen locked. Record starting and ending battery percentage and elapsed playing time. Do separate runs for a local download and Wi-Fi streaming. Keep the network and audio route the same between runs. Alternate run order over at least three repetitions. Report percentage-point change per hour and range. For a comparison with Apple Podcasts, repeat with the same feed, audio file and settings. Small changes may be below the resolution of the battery percentage indicator.

## Playback recovery

- Start the middle episode of a playlist, pause, terminate, relaunch and resume from the mini player. The next episode should follow the current playlist order. Repeat for Recent Episodes, Downloads, a followed show and an unfollowed RSS feed.
- Interrupt a long stream after playback has begun and allow its buffer to drain. Check Retry on the player, restore connectivity and tap it. Compare the resumed position with the last audible position.
- With a fully downloaded episode, relaunch in airplane mode, play, seek, lock the screen and resume.
