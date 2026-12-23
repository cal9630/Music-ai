# Draf jawaban pengajuan Spotify (Extended Quota / Business)

Salin dan tempel ke formulir. Sesuaikan bila pertanyaannya berbeda. Isi data pribadi sendiri.

**App name:** Cal Wave
**Platform:** Android (aplikasi Capacitor yang memuat web app) dan web
**Privacy policy URL:** https://cal9630.github.io/Music-ai/privacy.html

**What does your app do?**
Cal Wave is a hands-free voice controller for Spotify, designed for headset use. The user says a wake word ("Cal") and then a command such as playing a song or artist, skipping, or changing volume. An AI model interprets natural language commands. The app controls the user's own Spotify Premium playback through the Web API and does not stream, store or download audio.

**Which Spotify features/endpoints do you use and why?**
- Playback control (play, pause, next, previous, volume, queue, transfer) to carry out spoken commands.
- Search to find the tracks, albums or artists the user asks for.
- Currently playing / playback state to show the current track and keep the screen in sync.
- Library save and read to let the user like the current track.
- Artist albums and album tracks to show other albums by the artist being played.

**How do you comply with Spotify Developer Terms and Design Guidelines?**
- Official Spotify logo is shown wherever Spotify content appears, with a "Play on Spotify" link back to the Spotify app.
- Album artwork is shown uncropped and unaltered, with 8px corner radius.
- Content is never downloaded, cached for offline use or used to train AI. The share and download buttons open Spotify instead.
- Track titles, artist names and Spotify user data are never sent to the AI model. Only the user's spoken command text is sent.
- The app name does not contain "Spotify" and states it is not affiliated with Spotify.

**Why previous/next buttons?**
The app is voice-first, and "next song" and "previous song" are core spoken commands, so matching on-screen controls give a fallback when voice is not practical. Playback uses the standard Web API endpoints.

**Third-party data:** Synced lyrics come from lrclib.net, are off by default and are an opt-in user setting. They are unrelated to Spotify data.

**User base:** Initially a small private group (owner and invited testers). Business access is requested to release to the general public.

**Contact:** (isi email kamu)
