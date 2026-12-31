# Nicodroid (Nicotine+ for Android 16)

Native Kotlin + Jetpack Compose port of [Nicotine+](https://github.com/nicotine-plus/nicotine-plus) for the Soulseek peer-to-peer network, designed for vertical mobile screens with GTK4 / Libadwaita styling.

## Features
- Native binary Soulseek protocol engine (`SlskClient`, `SlskMessages`, `BinaryCodec`)
- Multi-tab **Search** with Tree View (`User → Folder → Files`) and filters
- **User Profile** with recursive shared directory tree and folder downloads
- **Downloads & Uploads** with SAF custom folder picker, SHA-256 duplicate detection, and CX File Explorer integration
- **Chat Rooms**, **Private Chat**, **Buddies**, **Interests**, **Wishlist**, and live **Log Pane**

## Build
```bash
export ANDROID_HOME=/path/to/Android/Sdk
./gradlew assembleDebug
```

## License
GNU General Public License v3.0 or later (`GPL-3.0-or-later`), matching Nicotine+.
