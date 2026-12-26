# ATVRelay source and notices

ATVRelay is free software under GPL-3.0-or-later. The repository at https://github.com/darvilp/ATVRelay contains the project, Gradle wrapper, Android manifests, build files and release scripts. Choose the tag matching the installed version, with a leading v. The release page links the complete project archive and this source index. The browser sender is part of the TV APK.

## Android libraries

The [phone](phone.tsv) and [TV](tv.tsv) inventories list the unmodified runtime artifacts by Maven coordinate, SHA-256 and original download URL. Source artifacts and POMs are in the same version directories where published. Each APK includes this directory for both roles so the notices travel with offline copies. The TV alone includes libmpv.

- AndroidX, Media3, Kotlin, Kotlin libraries, JetBrains annotations, Ktor, OkHttp, Okio, Typesafe Config, ZXing, JourneyApps, Guava and its support libraries, JSpecify, Jansi, Netty and Jetty ALPN API use [Apache 2.0](Apache-2.0.txt) terms. See [Netty notices](Netty.txt), [Netty's complete third-party license directory](https://github.com/netty/netty/tree/netty-4.2.2.Final/license), [JCTools](netty-jctools.txt) and [HPACK](netty-hpack.txt). The Gradle wrapper uses [Gradle 8.13](https://github.com/gradle/gradle/tree/v8.13.0) under Apache 2.0. See [Gradle notices](Gradle.txt).
- SLF4J uses the [MIT license](SLF4J.txt). OkHttp's compiled [Public Suffix List](OkHttp.txt) uses [MPL 2.0](MPL-2.0.txt). The [OkHttp 4.12 source](https://github.com/square/okhttp/tree/parent-4.12.0) contains its build logic.
- The TV uses dev.jdtech.mpv:libmpv:1.1.0 without changes. The [wrapper](libmpv-android.txt) is MIT. Its combined native distribution is [GPL-3.0-or-later](GPL-3.0.txt). See the [upstream component table](https://github.com/jarnedemeulemeester/libmpv-android/blob/85a2445098b7cba99576c2963b1417b17b4debdd/README.md#licensing).

## Corresponding native source

Download the [complete wrapper, JNI code, scripts and patches](https://github.com/jarnedemeulemeester/libmpv-android/archive/85a2445098b7cba99576c2963b1417b17b4debdd.tar.gz) for v1.1.0. In a fresh checkout, follow the [build instructions](https://github.com/jarnedemeulemeester/libmpv-android/blob/85a2445098b7cba99576c2963b1417b17b4debdd/buildscripts/README.md). The [version pins](https://github.com/jarnedemeulemeester/libmpv-android/blob/85a2445098b7cba99576c2963b1417b17b4debdd/buildscripts/include/depinfo.sh), [source retrieval script](https://github.com/jarnedemeulemeester/libmpv-android/blob/85a2445098b7cba99576c2963b1417b17b4debdd/buildscripts/include/download-deps.sh) and [per-library flags](https://github.com/jarnedemeulemeester/libmpv-android/tree/85a2445098b7cba99576c2963b1417b17b4debdd/buildscripts/scripts) specify the inputs. Use the following commands from the wrapper root to retrieve sources without installing the SDK.

~~~sh
cd buildscripts
bash include/download-deps.sh
~~~

For a complete rebuild use the upstream download, patch and build scripts in a disposable checkout. The download script can install host packages and SDKs. The patch step resets dependency trees. Use recursive checkouts for mbedTLS and libplacebo to include their pinned submodules.

| Original source at build version | Terms |
| --- | --- |
| [mpv 0.42.0](https://github.com/mpv-player/mpv/tree/v0.42.0) | [GPL-2.0-or-later](mpv.txt) |
| [FFmpeg 9.0.2](https://github.com/FFmpeg/FFmpeg/tree/n9.0.2) | [GPL-3.0-or-later for this build](FFmpeg.txt) |
| [libplacebo 7.387.0](https://code.videolan.org/videolan/libplacebo/-/tree/v7.387.0) | [LGPL-2.1-or-later](libplacebo.txt) |
| [libass 0.17.5](https://github.com/libass/libass/tree/0.17.5) | [ISC](libass.txt) |
| [Lua 5.2.4](https://www.lua.org/ftp/lua-5.2.4.tar.gz) | [MIT](Lua.txt) |
| [curl 8.23.0](https://curl.se/download/curl-8.23.0.tar.gz) | [curl](curl.txt) |
| [mbedTLS 3.6.7](https://github.com/Mbed-TLS/mbedtls/tree/v3.6.7) | [Apache 2.0](Apache-2.0.txt) |
| [FreeType 2.15.0](https://gitlab.freedesktop.org/freetype/freetype/-/tree/VER-2-15-0) | [FreeType](freetype.txt) or [GPL-2.0-or-later](GPL-2.0.txt) |
| [fontconfig 2.18.3](https://gitlab.freedesktop.org/fontconfig/fontconfig/-/tree/2.18.3) | [fontconfig](fontconfig.txt) |
| [FriBidi 1.0.18](https://github.com/fribidi/fribidi/tree/v1.0.18) | [LGPL-2.1-or-later](fribidi.txt) |
| [HarfBuzz 15.1.0](https://github.com/harfbuzz/harfbuzz/tree/15.1.0) | [Old MIT](harfbuzz.txt) |
| [libunibreak 8.0](https://github.com/adah1972/libunibreak/releases/download/libunibreak_8_0/libunibreak-8.0.tar.gz) | [zlib](libunibreak.txt) |
| [dav1d 1.5.4](https://code.videolan.org/videolan/dav1d/-/tree/1.5.4) | [BSD-2-Clause](dav1d.txt) |
| [libxml2 2.15.4](https://gitlab.gnome.org/GNOME/libxml2/-/tree/v2.15.4) | [MIT](libxml2.txt) |
