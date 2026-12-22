# <img src="./app/src/main/res/mipmap-xxxhdpi/ic_launcher.png" width="48"> Tahriyne Studio

An Android file manager and APK toolkit: decompile, edit, rebuild and sign, with an AI assistant that knows the project you are working on.

Made by Mohammed Tahriyne.

## What it does

| Area | What is in it |
|---|---|
| Files | Two-pane browsing, search including inside archives, archives opened as folders, recycle bin, checksums, root / Shizuku / Dhizuku access |
| APK tools | Install and sign, decompile and rebuild, manifest and resource editing, multi-dex browsing, dex and ARSC editors, JADX decompilation, protection detection, LSPatch mode, native library patching |
| Editors | Text and smali with syntax highlighting, AXML decoding, hex editor, compare text, structured formatting |
| Network | FTP, SFTP and FTPS servers and clients, WebDAV and SMB, saved profiles |
| Tools | Shell, SQLite viewer, logcat, OCR, partition dumper, boot image tools, ARM64 disassembler, file crypto, theme editor |
| Assistant | In-app AI chat that can read, search, edit, build and sign on the screen you are on, online through your own provider or offline on the phone |

## Install

Download the latest APK from [Releases](https://github.com/sbjmohammed295-boop/tahriyne-studio/releases). Android 6.0 or newer.

The builds published here are test builds signed with a debug key, so they install over each other and keep your data. They are not Play Store builds.

## The assistant and MedBack

The assistant works with two backends behind one loop:

- **Online**: any OpenAI-compatible provider, including free no-key ones. A free provider gets no tool list and is paced at one reply every 45 seconds, which is the provider's own limit.
- **On the phone**: a small local model (Qwen3.5 0.8B, 533 MB, Apache-2.0), downloaded from inside the app, checked against its size and sha256 before it is used. It runs offline. It is small: expect shorter answers and more mistakes, especially in smali.

What it will not do: help bypass another app's protection, claim a change works when it was not built and run, or help push malware onto another person's device. Everything else on your own files and your own phone is open to it.

## Support

- Telegram: [@mohammedtahriyne](https://t.me/mohammedtahriyne)
- YouTube: [@mohammedtahriyne](https://youtube.com/@mohammedtahriyne)
- PayPal: [medmed24@live.fr](https://www.paypal.com/donate/?business=medmed24%40live.fr&no_recurring=0&item_name=Support+Tahriyne+Studio)

## Licence

Tahriyne Studio is free software under the [GNU GPL v3](LICENSE). It is built partly on open-source code by Abdurazaaq Mohammed and other authors, used under the GPL v3 and other licences, with all original copyright notices kept. The full list of open-source projects and their licences is in the app, on the About screen.
