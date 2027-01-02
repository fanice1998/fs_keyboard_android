FsKeyboard
Copyright 2026 the FsKeyboard authors

Licensed under the Apache License, Version 2.0 (the "License");
you may not use this file except in compliance with the License.
You may obtain a copy of the License at

    http://www.apache.org/licenses/LICENSE-2.0

Unless required by applicable law or agreed to in writing, software
distributed under the License is distributed on an "AS IS" BASIS,
WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
See the License for the specific language governing permissions and
limitations under the License.

Third-party boundaries
----------------------

This repository is an original Android input-method skeleton for Taiwan
zhuyin. It does not contain source from GPL input-method front ends
(including Trime and fcitx5-android) and it does not contain rime-bopomofo,
rime-luna-pinyin, or rime-prelude, which are LGPL-3.0. The keyboard positions
follow the standard Taiwan bopomofo layout. The schema algebra is an original
one-to-one map from those glyphs to ASCII keys.

librime is BSD-3-Clause and is no longer linked. Headers and built libraries under third_party/librime are not
part of the build and are not vendored here.

OpenCC is Apache-2.0. app/src/main/assets/rime/shared/opencc/t2tw.json follows
the OpenCC "t2tw" profile (Traditional Chinese, OpenCC standard, to Taiwan
standard). s2tw.json is the OpenCC "s2tw" profile and is unused unless a
simplified lexicon replaces the sample. The binary dictionaries these configs
name are not included; install them from an OpenCC distribution with
tools/install-shared-data.sh.

fs_zhuyin.dict.yaml has two parts. The phrases and the original sample rows
were written for this project and are not a dictionary dump. Single-character
readings in CNS 11643 planes 1 and 2 are derived from the Ministry of Digital
Affairs full repertoire (數位發展部，CNS11643 中文標準交換碼全字庫，
https://www.cns11643.gov.tw). The phonetic table was joined to that release's
Unicode mapping (https://data.gov.tw/dataset/5961) under the Open Government
Data License, version 1.0. This file is a modification of that data: CNS codes
were replaced with Unicode characters, the neutral-tone mark was moved to the
end of each syllable, planes other than 1 and 2 were left out, rows already in
the project sample were not repeated, and each imported row was given a weight.
The Ministry does not endorse this product.

Imported weights use Unicode Unihan kGradeLevel when present, then whether
kUnihanCore2020 includes Taiwan (Unicode 18.0.0). Copyright © 1991-2026
Unicode, Inc. Unicode data is used under the Unicode Terms of Use,
https://www.unicode.org/copyright.html. The data files are provided "AS IS",
without warranty.

data/lexicon/mcbopomofo.tsv is converted by
tools/import-mcbopomofo.py from the data.txt that McBopomofo builds from its
Source/Data (https://github.com/openvanilla/McBopomofo, commit
be6564acad6c4d3265c34a2e1a872d80f9db6068). McBopomofo is MIT License,
Copyright (c) 2011-2026 Mengjuei Hsieh et al. Its multi-character phrases were
originally derived from tsi.src of libtabe, which is BSD licensed. The
conversion keeps the readings, phrases and log-probability scores, and drops
punctuation, symbols and date macros. Permission is hereby granted, free of
charge, to any person obtaining a copy of this software and associated
documentation files (the "Software"), to deal in the Software without
restriction, including without limitation the rights to use, copy, modify,
merge, publish, distribute, sublicense, and/or sell copies of the Software, and
to permit persons to whom the Software is furnished to do so, subject to the
following conditions: The above copyright notice and this permission notice
shall be included in all copies or substantial portions of the Software. THE
SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED,
INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A
PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR
COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER
IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN
CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

data/lexicon/bigram.tsv holds word-pair probabilities counted from the Leipzig
Corpora Collection corpus zho-trad_newscrawl_2011_1M (https://wortschatz.uni-leipzig.de),
which is licensed under CC BY. D. Goldhahn, T. Eckart and U. Quasthoff: Building
Large Monolingual Dictionaries at the Leipzig Corpora Collection: From 100 to 200
Languages. In: Proceedings of the 8th International Language Resources and
Evaluation (LREC'12), 2012. The text was split into words with mcbopomofo.tsv and
only pairs seen five times or more were kept; no sentence of the corpus is included.

app/src/main/assets/lexicon/english.tsv holds English word counts from the word
table of the Leipzig Corpora Collection corpus eng_news_2024_300K, also CC BY
(same citation). Words seen fewer than five times were dropped. Two-letter
words need at least 100 so a fragment such as "th" is not its own word. The
list keeps the 40,000 most frequent of what remains. No sentence of the corpus
is included.
data/lexicon/english_extra.txt adds technical words; a word missing from the news
counts, or rarer than the 5000th news word, is stored at that word's count.

The keyboard looks phrases up in mcbopomofo.tsv first. fs_zhuyin.dict.yaml adds
the readings that table lacks, ranked below every table row. Both are compiled
into app/src/main/assets/lexicon/lexicon.bin at build time.

engine/feixue_net, which runs the word choice models, is original and has no
dependencies. The library built from it, libfeixue_net.so, contains parts of the
Rust standard library, Copyright (c) The Rust Project Developers, used under the
Apache License, Version 2.0 (it is also offered under the MIT license), and of
LLVM's libunwind and compiler-rt from the Android NDK, under the Apache License,
Version 2.0 with LLVM Exceptions. The text of the Apache License ships in the
app as app/src/main/assets/licences/apache-2.0.txt.

engine/voice_net, which turns speech into text offline, is built from it and
TinyASR 0.2.0 (https://github.com/dkaraush/tinyasr), by its authors, published by
Telegram, under the Apache License, Version 2.0. The library, libvoice_net.so,
also contains the same parts of the Rust standard library and of LLVM as above.

The model for offline voice is not in the app. When the user asks for it, the app
downloads two files from the TinyASR repository. The speech model (zh.tzf) is
under the Apache License, Version 2.0. It was trained by TinyASR's authors mainly
on YODAS v3 (https://huggingface.co/datasets/espnet/yodas3, ESPnet, CC BY 3.0,
https://creativecommons.org/licenses/by/3.0/), a corpus of YouTube audio under
Creative Commons licenses; its dataset card names the sources. The voice detector
(silero_vad.onnx) is Silero VAD (https://github.com/snakers4/silero-vad), MIT
License, Copyright (c) 2020-present Silero Team:

Permission is hereby granted, free of charge, to any person obtaining a copy of
this software and associated documentation files (the "Software"), to deal in the
Software without restriction, including without limitation the rights to use, copy,
modify, merge, publish, distribute, sublicense, and/or sell copies of the
Software, and to permit persons to whom the Software is furnished to do so,
subject to the following conditions: The above copyright notice and this
permission notice shall be included in all copies or substantial portions of the
Software. THE SOFTWARE IS PROVIDED "AS IS", WITHOUT WARRANTY OF ANY KIND, EXPRESS
OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY,
FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE
AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY,
WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN
CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.

Handwriting is read by Google ML Kit Digital Ink Recognition
(com.google.mlkit:digital-ink-recognition), used under the ML Kit Terms of
Service, https://developers.google.com/ml-kit/terms. It needs parts of Google
Play services (com.google.android.gms:play-services-base, -basement and -tasks),
used under the Android Software Development Kit License. These are not open
source. The notices of the open source software in them are in
app/src/main/assets/licences/google.txt, which ships in the app.
tools/library-notices.py writes that file.

The app also contains these libraries, all under the Apache License, Version
2.0: AndroidX (The Android Open Source Project), the Kotlin standard library and
kotlinx.coroutines (JetBrains and contributors), Google DataTransport and
Firebase components (Google), OkHttp and Okio (Square), JSpecify, and
javax.inject.

The word tables and models of the word engine are not in git. tools/fetch-feixue.sh
downloads them, and the build puts them into the app. They are under CC BY-SA 4.0.
Their sources, what was changed and every notice they need are in the NOTICE.txt
that comes with them, which ships in the app as assets/feixue/NOTICE.txt.

app/src/main/assets/word-rules/*.tsv are from BopoMola v1.0.0, CC0 1.0.

app/src/main/assets/trade-words/*.tsv, the words of single trades, are under
CC BY-SA 4.0 (https://creativecommons.org/licenses/by-sa/4.0/). They were made
for this project from these sources; docs/trade-words.md says how. They hold
words, readings and numbers, and no sentence of any source.
- Terms of the National Academy for Educational Research, Taiwan (國家教育研究院
  樂詞網, https://terms.naer.edu.tw), which may be used freely when the source is
  named. Terms were split, selected and given readings and chances.
- Chinese Wikipedia (https://zh.wikipedia.org), CC BY-SA 4.0, by its authors:
  how often words, Chinese and English, occur in articles of each field, names
  of articles, names of companies, and titles of games, anime and manga.
  Converted to Taiwan's characters.
- The Chinese interface texts of TypeScript, Apache Airflow, Apache Superset,
  Home Assistant and Node-RED (Apache License 2.0), Monaco Editor (MIT License,
  Copyright (c) 2016 - present Microsoft Corporation), Django (BSD 3-Clause,
  Copyright (c) Django Software Foundation and individual contributors) and
  JupyterLab (BSD 3-Clause, Copyright (c) Project Jupyter Contributors): only
  how often words occur in them.

app/src/main/assets/emoji_words.tsv, the words of the emoji search, is made by
tools/build-emoji-words.py from the emoji names and keywords for zh-Hant and en
of Unicode CLDR 49.1 (npm packages cldr-annotations-full and
cldr-annotations-derived-full 49.1.0) and CLDR's emoji-test.txt. It is a
modified copy: the data is turned around from emoji to word, words that point at
the wrong emoji are left out, and the project's own words from tools/emoji-words/
and readings from mcbopomofo.tsv are added. Unicode's data files are under this
license, which also ships in the app as assets/emoji_words_license.txt:

UNICODE LICENSE V3

COPYRIGHT AND PERMISSION NOTICE

Copyright © 2001–2026 Unicode, Inc.

NOTICE TO USER: Carefully read the following legal agreement. BY
DOWNLOADING, INSTALLING, COPYING OR OTHERWISE USING DATA FILES, AND/OR
SOFTWARE, YOU UNEQUIVOCALLY ACCEPT, AND AGREE TO BE BOUND BY, ALL OF THE
TERMS AND CONDITIONS OF THIS AGREEMENT. IF YOU DO NOT AGREE, DO NOT
DOWNLOAD, INSTALL, COPY, DISTRIBUTE OR USE THE DATA FILES OR SOFTWARE.

Permission is hereby granted, free of charge, to any person obtaining a
copy of data files and any associated documentation (the "Data Files") or
software and any associated documentation (the "Software") to deal in the
Data Files or Software without restriction, including without limitation
the rights to use, copy, modify, merge, publish, distribute, and/or sell
copies of the Data Files or Software, and to permit persons to whom the
Data Files or Software are furnished to do so, provided that either (a)
this copyright and permission notice appear with all copies of the Data
Files or Software, or (b) this copyright and permission notice appear in
associated Documentation.

THE DATA FILES AND SOFTWARE ARE PROVIDED "AS IS", WITHOUT WARRANTY OF ANY
KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF
MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT OF
THIRD PARTY RIGHTS.

IN NO EVENT SHALL THE COPYRIGHT HOLDER OR HOLDERS INCLUDED IN THIS NOTICE
BE LIABLE FOR ANY CLAIM, OR ANY SPECIAL INDIRECT OR CONSEQUENTIAL DAMAGES,
OR ANY DAMAGES WHATSOEVER RESULTING FROM LOSS OF USE, DATA OR PROFITS,
WHETHER IN AN ACTION OF CONTRACT, NEGLIGENCE OR OTHER TORTIOUS ACTION,
ARISING OUT OF OR IN CONNECTION WITH THE USE OR PERFORMANCE OF THE DATA
FILES OR SOFTWARE.

Except as contained in this notice, the name of a copyright holder shall
not be used in advertising or otherwise to promote the sale, use or other
dealings in these Data Files or Software without prior written
authorization of the copyright holder.

SPDX-License-Identifier: Unicode-3.0

app/src/main/assets/themes/*.webp are the default keyboard backgrounds. They
were computed for this project by tools/theme-backgrounds/make.py. No photo,
stock image or generated third-party artwork was used.

app/src/main/res/font/keys_*.ttf are key label fonts, licensed under the SIL
Open Font License, Version 1.1. tools/fetch-key-fonts.py cuts them down to the
characters the keys use and renames them: FsKeys Round from Chiron GoRound TC,
FsKeys Soft from Huninn, FsKeys Kai from LXGW WenKai TC, FsKeys Serif from Noto
Serif TC. The copyright lines and the license are in
app/src/main/assets/fonts/OFL.txt, which ships in the app.
