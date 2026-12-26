# ATVRelay playback check

The offline test package uses an original 40-second test card. Each video has a visible clock, a moving marker, two synthetic English speech tracks and eight numbered caption cues. There is no music. These files work offline after transfer.

1. Open ATVRelay on TV. Scan the guest QR, select **Drop to send or choose a file** and choose `ATVRelay-check.mp4`. Or open the TV address on a desktop and drop the file. Wait for the receipt.
2. Use the TV remote to open Inbox and play the video. Press Up for controls. In **Audio & CC**, select the other English track. Listen for the voice saying “audio track two.” Turn captions on and check that the marker number changes every five seconds.
3. With controls hidden, press OK to pause. Press Right and release to seek forward ten seconds. Confirm that the clock jumps once and playback stays paused. Resume, change the player under **Options**, and compare the clock with the position before the switch. There should be one audible voice at a time.
4. For a second format, send `ATVRelay-check.mkv` and play it from Inbox. For a phone-dependent test, use Android Share to send the MP4 through the native app as a stream. Try seeking with the phone locked.

The VTT file is a separate copy of the captions for developer tests with an authorized HTTPS origin. The videos already contain captions. Uploading the VTT alone to Inbox does not attach it automatically.

## Regenerate

Run `tools/playback-sample.sh [output-directory]` from the project root. Requires Bash and FFmpeg with libx264, drawtext and libflite. Set `FONT_DIR` to the location of DejaVu Sans Bold and DejaVu Sans Mono if needed. Output defaults to `build/playback-sample`. Running again replaces the three test files in that directory. No web service or external footage is needed.
