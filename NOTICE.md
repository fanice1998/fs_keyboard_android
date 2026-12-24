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

ONNX Runtime for Android (com.microsoft.onnxruntime:onnxruntime-android) is
MIT, Copyright (c) Microsoft Corporation. The word engine calls its public Java
API. Its license and the notices of the software in it are in
app/src/main/assets/licences/onnxruntime.txt, which ships in the app.

Handwriting is read by Google ML Kit Digital Ink Recognition
(com.google.mlkit:digital-ink-recognition), used under the ML Kit Terms of
Service, https://developers.google.com/ml-kit/terms. It needs parts of Google
Play services (com.google.android.gms:play-services-base, -basement and -tasks),
used under the Android Software Development Kit License. These are not open
source. The notices of the open source software in them are in
app/src/main/assets/licences/google.txt, which ships in the app.
tools/library-notices.py writes both files.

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

app/src/main/assets/themes/*.webp are the default keyboard backgrounds. They
were computed for this project by tools/theme-backgrounds/make.py. No photo,
stock image or generated third-party artwork was used.

app/src/main/res/font/keys_*.ttf are key label fonts, licensed under the SIL
Open Font License, Version 1.1. tools/fetch-key-fonts.py cuts them down to the
characters the keys use and renames them: FsKeys Round from Chiron GoRound TC,
FsKeys Soft from Huninn, FsKeys Kai from LXGW WenKai TC, FsKeys Serif from Noto
Serif TC. The copyright lines and the license are in
app/src/main/assets/fonts/OFL.txt, which ships in the app.
