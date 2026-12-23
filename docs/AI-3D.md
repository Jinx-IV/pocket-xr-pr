# AI 3D (experimental)

Shows the flat picture in one window at a time with depth. Off by default, and only in builds that carry its depth model:
an ordinary build has neither the model nor the setting. Tried once, on 23 Dec 2026, on a Galaxy Z Flip 7 with
the XREAL Aura (test build ai3dtest1): the model ran on the graphics chip (about 6 maps a second, 2.8 % of the Space's
frames missed) and on the processor (0.8 % missed), but the picture kept adjusting and smeared, and was uncomfortable to
watch. With `DepthSteady`, the map before keeping its own motion, and a smaller shift (ai3dtest2, same day and devices)
there was no smearing and it was much better, but the picture was sometimes seen to turn 3D when a new scene started. Both
chips made about 6 maps a second; the Space missed 1.4 % of its frames with the graphics chip, 1.8 % with the processor
and 0.7 % with AI 3D off, over about two minutes each and not with the same heat or touches, so neither chip is shown to
be better. Depth easing in at a new scene and the speed hint for tidying maps came after that (ai3dtest3): new scenes
eased into 3D smoothly. The video felt low in frame rate. YouTube's decoder was
set up for 30 fps, and it sent 31 to 39 pictures a second with AI 3D on the processor and 32 to 39 with it off, nearly all
of them shown. A 60 fps video has not been measured.

In ai3dtest3 the Space missed 0.3 to 0.8 % of its frames with the processor and 0.8 to 2.6 % with the graphics chip, and
the model loaded in under half a second against 4 to 6. So the processor is the default. All of this is one phone, and the
runs were not at the same heat.

The idea, the shader and most of the numbers are MUYYUM's, from their fork of Pocket XR
([Discussion 456](https://github.com/pocket-xr/pocket-xr/discussions/456), GPLv3 like Pocket XR).

## Where it works

- On a phone running the Space, with the Space in side by side 3D (the 3D setting on, and the glasses in their own 3D
  mode). It does not switch the glasses itself.
- On from the AI button above a window or the Menu's This window, for that app and remembered (it asks the glasses for 3D
  too), or for every window from Spatial windows' settings on the phone. The 3D button further right, a split frame, is
  Side by side 3D: only for videos made of two halves.
- One window at a time: the focused one, or the last one with depth while the focused one has none. Not a window already
  showing Side by side 3D (turning AI 3D on turns that off for the app), nor a PC screen's stream.
- Not on the XREAL Aura's puck: Android XR draws the windows there, not Pocket XR.

## How it works

1. `WindowDepth` draws the window's picture small and reads it back without waiting for the GPU (a fence, polled).
2. A thread of its own runs Depth-Anything-V2-Small at 224 x 126 (`Ai3dModel`, LiteRT) holds its guesses
   steady from one to the next (`DepthSteady`) and cleans the map up (`DepthRefine`). On the graphics chip it asks for low priority. If the chip refuses the model, the processor runs it.
3. `DepthMotion` follows the picture between maps, so an edge keeps its depth while it moves.
   It also sees a scene cut, within a frame or two. The new scene is then flat until its own first map is in, and its
   depth grows over a second (`Ai3d.rise`), so an old scene's depth is not left on a new one.
4. The window's shader (`GlKit`, `WARP`) shifts the picture for each eye. It is a program of its own, made when first
   needed. The windows' ordinary shaders are the same as without AI 3D.

`Ai3d` holds the numbers. A map is made every 100 ms at most: half as often when the Space misses more than 1 frame in
60, a quarter as often from 1 in 10, and half as often again when the phone is warm. A still picture keeps the map it
has. At severe heat the window goes flat until the phone cools.

## Making a build with it

Put the model at `app/src/ai3d/assets/ai3d/dav2s_224x126_fp16.tflite` (49 MB, never committed) and build as usual, for
GitHub or Google Play. The build then also takes LiteRT's GPU runner. `tools/ai3d-model.py half` makes the file, and
checks its SHA-256 (`4ac66ef67f48098cac87592ce8bb9accc89f7d3b45925e97bf5442a8932e8032`), from the 97 MB one in MUYYUM's
fork (SHA-256 `c92ed8c1abdee828d0020b4457add8af024150e7e723c8047480c8902ed0cd95`), which the test builds ai3dtest1 to 3
used. The large weights are kept as 16 bit numbers, and LiteRT turns them back to 32 bit when it loads them.

`tools/ai3d-model.py compare` on 23 Dec 2026, against the official Depth-Anything-V2-Small-hf weights (Hugging Face commit
`5426e4f0f36572d16453bbda7a8389317b1bef99`, Apache 2.0, SHA-256
`3152477ce0d8d6978d76b995120de97cb5b928701fd0f817769f59e249a16b70`): of the fork's 261 blocks of weights 256 are identical,
one is the official patch positions resized to this picture size (to within 1e-7), and four are all zeros where the
official model has no such weights. The official weights it leaves out are the mask token and the first fusion layer's
first block, not used here, and one single number that was too small to compare.

On a PC the two gave the same depth for three pictures, the same three darkened, and black, white and noise: at most
0.9 % of the picture's depth range apart, 0.24 % or less on average, at about the same speed (34 and 32 ms). The 49 MB
file has not been run on a phone.

## Logs from users

Send logs to Mike carries AI 3D's own log as `ai-3d.txt` (`Ai3dLog`) once AI 3D has run: the settings, the phone's chip,
which engine ran the model, why a window stayed flat, and every 5 s its speed, the window's new pictures a second, frames missed and heat. About six
hours of use at most. No pictures, and not which app was shown.

## What to check on a phone

The `PocketXR/Ai3d` log line, every 5 s, says which chip runs the model, maps a second, the model's time and the share of
frames the Space misses. Compare with AI 3D off, same video, same windows:

- Is the depth steady now? The log line gives the cuts seen and how unlike each map is to the last.
- Frames missed on the graphics chip, and on the processor.
- Heat after 15 minutes, and battery used.
- Edges, faces, subtitles, scene cuts and scrolling text on the glasses.
