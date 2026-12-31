#!/usr/bin/env python3
"""Builds Valet's Amharic word list from the AfriBERTa corpus.

The keyboard downloads the result (it isn't in the APK); see Dictionaries.kt
for the pinned URL and checksum. Rebuilding with the same inputs gives the
same bytes, so the checksum in the app can be checked against this script.

    python3 tools/dictionary/build.py <afriberta amharic train.txt> am-words-1.txt.gz

Output (gzipped UTF-8 text, one record per line, tab-separated):
    # comment lines (format version, source, license)
    w <word> <count>              words, most frequent first; line order = index
    n <index> <i1>,<i2>,...       the words that most often follow word <index>

The corpus is castorini/afriberta-corpus (Apache-2.0) on Hugging Face,
revision SOURCE_REVISION, file amharic/train.zip.
"""
import collections
import gzip
import re
import sys

SOURCE_REVISION = "d83da9653ef2a5f823c3693a28018e3009464522"
FORMAT = 1
# Amharic glues prefixes and suffixes onto words, so a big list is needed:
# 100k words cover ~89% of held-out text (20k only ~76%).
MAX_WORDS = 100_000
# Pairs seen fewer times are mostly noise from the news crawl.
MIN_PAIR_COUNT = 4
NEXT_PER_WORD = 6

# Ethiopic syllables only (U+1200–U+135A); punctuation and numerals split words.
WORD = re.compile(r"[ሀ-ፚ]+")


def words(path):
    with open(path, encoding="utf-8", errors="ignore") as f:
        for line in f:
            # A line is a paragraph: don't pair the last word of one with the first of the next.
            yield None
            yield from WORD.findall(line)


def main(source, out):
    counts = collections.Counter()
    pairs = collections.Counter()
    prev = None
    for w in words(source):
        if w is not None:
            counts[w] += 1
            if prev is not None:
                pairs[(prev, w)] += 1
        prev = w
    # Ties broken by the word itself so the output is deterministic.
    vocab = [w for w, _ in sorted(counts.items(), key=lambda kv: (-kv[1], kv[0]))[:MAX_WORDS]]
    index = {w: i for i, w in enumerate(vocab)}
    following = collections.defaultdict(list)
    for (a, b), c in pairs.items():
        if c >= MIN_PAIR_COUNT and a in index and b in index:
            following[index[a]].append((-c, index[b]))
    lines = [
        f"# valet-dict {FORMAT} am",
        f"# source castorini/afriberta-corpus@{SOURCE_REVISION} amharic/train",
        "# license Apache-2.0 (AfriBERTa corpus, Ogueji et al. 2021)",
    ]
    lines += [f"w\t{w}\t{counts[w]}" for w in vocab]
    for i in sorted(following):
        best = [str(j) for _, j in sorted(following[i])[:NEXT_PER_WORD]]
        lines.append(f"n\t{i}\t{','.join(best)}")
    data = ("\n".join(lines) + "\n").encode("utf-8")
    # mtime=0 keeps the gzip header, and so the checksum, reproducible.
    with open(out, "wb") as f:
        f.write(gzip.compress(data, compresslevel=9, mtime=0))
    print(f"{len(vocab)} words, {len(following)} with next words, {len(data)} bytes -> {out}")


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
