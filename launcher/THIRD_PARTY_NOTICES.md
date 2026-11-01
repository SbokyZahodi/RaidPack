# Third-party components — launcher 0.2.0

The desktop shell uses Electron 45.0.0 (MIT), including its Chromium/Node.js
dependencies. Retain Electron's LICENSE and LICENSES.chromium.html from the
packaged distribution. Source: https://github.com/electron/electron/tree/v45.0.0

The installer core runs in a separate JVM. Its replaceable JARs remain under
resources/backend/app; retain their bundled license resources.

| Component | Pinned version | License / source |
| --- | --- | --- |
| Gson | 2.11.0 | Apache-2.0, https://github.com/google/gson/tree/gson-parent-2.11.0 |
| JNA / JNA platform | 5.15.0 | Apache-2.0 OR LGPL-2.1-or-later, https://github.com/java-native-access/jna/tree/5.15.0 |
| Error Prone annotations | 2.27.0 | Apache-2.0, https://github.com/google/error-prone |
| @electron/packager (build only) | 20.3.0 | BSD-2-Clause, https://github.com/electron/packager |

Modern UI, LWJGL, Arc3D, ICU4J, fastutil and SLF4J are no longer launcher
dependencies. Modern UI in the Minecraft modpack is a separate game dependency.

The launcher includes the existing Project Y menu illustration and a code-drawn
Project Y icon. Java runtime is generated from the packager's JDK; verify that
JDK's redistribution terms before public distribution and retain its legal/
directory. The independently pinned game runtime requires the same review.

Minecraft client/assets are fetched from Mojang sources. Forge and its
dependencies are fetched from their official sources. Game mods, resource packs
and map content require their own reviewed publisher lock and attribution.
