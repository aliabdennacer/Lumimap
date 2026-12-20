# LumiMap — projection mapping for the Xiaomi Smart Projector L1

[![Build APK](https://github.com/aliabdennacer/Lumimap/actions/workflows/build.yml/badge.svg)](https://github.com/aliabdennacer/Lumimap/actions/workflows/build.yml)

**🌐 Website:** https://aliabdennacer.github.io/Lumimap/ · **⬇ Download:** [LumiMap.apk](https://github.com/aliabdennacer/Lumimap/releases/latest/download/LumiMap.apk)

![LumiMap](docs/assets/og.png)

LumiMap runs **directly on the projector** (Google TV / Android TV). You don't need a phone
cable or a laptop. Use the projector remote to place surfaces. You can also open the phone
remote page on any phone that is on the same Wi-Fi.

## What it does
- **Corner-pin surfaces**: add as many shapes as you need. Each one gets a true perspective
  warp, so content stays straight on boxes, walls, doors, stairs and furniture.
- **16 built-in visuals**: Rainbow flow, Plasma, Pulse, Scan line, Neon edges, Waves, Fire,
  Checker flip, Sparkle, Radial burst, Fill up, Digital rain, Color cycle, Strobe, Solid
  color and an **Alignment grid**.
- **🎂 Birthday pack**: premium 3D blue Confetti, Silk ribbons, Curly streamers, Balloons, Fireworks, Candles, Party lights and Gift wrap,
  plus **3D blue chrome text**, a waving **3D birthday ribbon banner** text style ("Happy Birthday, Ali!") and a one-click **Birthday party** that
  sets up the whole show, and a **countdown + fireworks finale** (3D numbers count down with beeps, then 15 s
  of fireworks). Open both from Menu → Birthday party or the Birthday section on the phone page.
- **👶 Baby pack**: Teddy bears, Bubbles, Moon & stars, Clouds & rainbow, Toy blocks and Rubber ducks in soft
  pastels, a **Pastel baby** text style and a one-click **Baby birthday party** ("Happy 1st Birthday, Adam!").
- **Your own videos and images**: upload them from your phone. Videos loop.
- **Per-surface color, speed and brightness**, plus hide, duplicate and delete.
- **Auto show** changes the visuals on its own. You also get **Blackout** and an
  **alignment grid on all surfaces**.
- **4 scene slots** for saving and loading. Your work also saves automatically.

## New in this version
- **🎵 Music sync** – upload a song from your phone; it plays through the projector and the visuals pulse
  on the beat (no microphone needed; the song is analyzed on the projector). Auto show changes every 16 beats.
- **💌 Guest wishes wall** – guests scan a QR code, type a wish (English or Arabic) and it appears on the wall.
  Add a *Wishes* object and a *Guest QR code* object; moderate or clear wishes from the phone.
- **📷 Wall-photo editing** – the projector shows a white frame, you photograph the wall and tap its 4 corners;
  the phone editor then shows your real wall behind the shapes.
- **Shapes & masks** – rectangle, circle, rounded, triangle, hexagon, soft edges, and ⬛ mask objects that keep
  light off a TV, window or faces.
- **Smooth transitions** between visuals, **🎉 party buttons** (fireworks, confetti, ribbons, streamers, flash),
  and **export / import** of all scenes.
- **🎊 Occasion packs** – Eid, Ramadan, Qatar National Day, wedding, graduation and new baby, each with visuals,
  colors and a bilingual sign. **Arabic text** works everywhere, with quick Arabic messages.
- **🎞 Photo slideshow** of your uploaded images with slow zoom and crossfades.
- **Building-mapping effects** – edge trace, tile flip and depth tunnel.
- **🎬 Show timeline** – chain steps (occasion, song, countdown, fireworks, visuals…) and play them with one tap;
  **⏰ schedule** a daily start time and set a **sleep timer**.

## Many objects, each with its own controls
Every shape on the wall is an **object** (a box, the cake, a door…). On the phone page the
**Objects** panel lists them all. Give each one a name, pick its own visual, color and brightness,
hide it, or 🔒 lock it so it can't be dragged by accident. **Add several…** creates 2–8 objects at once
in a tidy grid, ready to drag onto your real objects.

## Clean projection (visuals only)
On by default. The projector shows **only your visuals**: no hints, QR code, pop-up messages or
outlines. Outlines appear only when you choose to edit from the remote, or turn on
"Show outlines on the wall while I drag" on the phone. Toggle it in Menu or under **Show** on the phone.

## Remote control (projector remote)
| Mode | Key | Action |
|---|---|---|
| Show | OK | Open the menu |
| Show | ◀ ▶ | Change the visual on the selected surface |
| Show | ▲ ▼ | Select the previous or next surface |
| Show | BACK | Exit |
| Edit | ◀ ▲ ▼ ▶ | Move the active corner (1 px per tap; hold to go faster) |
| Edit | OK | Next corner: TL → TR → BR → BL → whole surface |
| Edit | Hold OK | Open the menu |
| Edit | BACK | Finish editing |

## Edit live from your phone
Scan the QR code on the projector when LumiMap starts, or open the menu and choose
**Phone remote** to see the code and address, for example `http://192.168.1.23:8080`. Open it in your phone's browser. The phone must be on the same
Wi-Fi as the projector. From that page you can:
- see a **live preview** of what's on the wall, including your videos and images, with a full-screen mode
- drag corner dots with your finger while it projects. Outlines appear on the wall while you drag
- use the nudge pad for 1, 5 or 20 px steps
- pick visuals, colors, speed and brightness
- **upload videos and images** (MP4, MKV, WEBM, MOV, JPG, PNG, WEBP)
- turn on outlines, the grid, Auto show, Blackout and sound
- save and load scenes

## Build the APK (no coding needed, using GitHub)
1. Create a new GitHub repository and upload everything in this folder.
   Keep the `.github` folder.
2. Open the **Actions** tab. The **Build APK** run starts on its own. If it doesn't, click
   **Run workflow**.
3. When it finishes (about 3–5 minutes), the APK is published as **LumiMap.apk** on the
   [latest release](https://github.com/aliabdennacer/Lumimap/releases/latest). It's also
   attached to the run as **LumiMap-apk**.

You can also open the folder in **Android Studio** and choose **Build → Build APK(s)**.

## Install on the L1
1. On the projector, go to **Settings → System → About** and click **Android TV OS build**
   7 times to turn on Developer options.
2. Install the APK in one of these ways:
   - **Send Files to TV** app (on the phone and the projector), then open the APK with a file
     manager on the projector.
   - **Downloader** app: upload the APK somewhere (Google Drive or GitHub release) and open
     the link.
   - USB stick and a file manager app.
3. When asked, allow **Install unknown apps** for the app you used.
4. LumiMap now appears in your apps row.

## Tips for good mapping
- **Turn off the L1's auto keystone and obstacle avoidance** in projector settings, and keep
  the projector still. Otherwise the image shifts and your corners won't line up.
- Start with **Alignment grid on all**, pin every corner, then switch to visuals.
- Dark rooms work best, because the L1 has 200 ISO lumens. Use white or light surfaces and
  dark backgrounds.
- The L1 can usually decode 1–2 videos at the same time. For more surfaces, use the built-in
  visuals, which are generated live on the GPU.
- Video sound is **off** by default. Turn it on in the menu.
- Anyone on your Wi-Fi who opens the address can control the show.
