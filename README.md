# funeKIT

The UI kit funePLAY and funeCOMP share: scale, tokens, touch, motion, page stack, rows, overlays, Quickplay and the
now playing layout, in the form funeOS draws them; the player and library seam (`:api`), a made up library for debug
builds (`:fake`), the music screens (`:screens`) and a control for debug builds that device checks use over adb
(`:drive`).

Each app takes it as a submodule at `kit/` and pins one commit in `kit.pin` (`tools/kitset.sh`, `funekit.pin`).

The `player/` files under `tokens/funeos/` are funeOS files, copied unchanged; the `SOURCE` pin beside them is the kit's
own. Selawik ships with its OFL text (`kit/src/main/assets/OFL-Selawik.txt`). The CJK faces are funeOS's, NotoSansHans
DemiLight (Apache 2.0), NanumGothic Bold (OFL 1.1) and the static MV's Noto Serif JP cut (OFL 1.1), with their texts in
the same folder and their sources in `kit/fonts/SOURCE`.

The icon paths in `tokens/funeos/player/gfx/glyph.cpp` are funeOS's own drawings. Until the funeOS v0.6.1 set, that file
held `home`, `disc` and `gear` paths redrawn from Radix Icons 1.3.2 (https://github.com/radix-ui/icons), and this
repo's history still does. Radix Icons is under the MIT License:

```text
Copyright (c) 2022 WorkOS

Permission is hereby granted, free of charge, to any person obtaining a copy
of this software and associated documentation files (the "Software"), to deal
in the Software without restriction, including without limitation the rights
to use, copy, modify, merge, publish, distribute, sublicense, and/or sell
copies of the Software, and to permit persons to whom the Software is
furnished to do so, subject to the following conditions:

The above copyright notice and this permission notice shall be included in all
copies or substantial portions of the Software.

THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR
IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER
LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM,
OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE
SOFTWARE.
```

GPL-3.0-or-later (`LICENSE`).

## Support Me

fune is a hobby project that I work on in my free time. Any support is greatly appreciated! Every donation goes toward
buying more DAPs for my GAS, I mean more device support.

[Support me on Ko-fi](https://ko-fi.com/seilent)
