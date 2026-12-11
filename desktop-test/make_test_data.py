#!/usr/bin/env python3
"""Builds the fake game folder used by the ZiiJhayPack desktop proof.

Deterministic (fixed seed). Layout mimics a game package folder:
  game/
    main.obb            random bytes (already compressed in real life)
    readme.txt          small text
    data/
      text_big.txt      highly compressible repeated text
      blob.bin          large, partly compressible
      config.xml        small text
      empty_dir/        an empty folder (must survive the round trip)
"""
import os
import random
import shutil

HERE = os.path.dirname(os.path.abspath(__file__))
GAME = os.path.join(HERE, "originals", "game")

if os.path.exists(os.path.join(HERE, "originals")):
    shutil.rmtree(os.path.join(HERE, "originals"))
os.makedirs(os.path.join(GAME, "data", "empty_dir"))

rng = random.Random(20261205)

# Random bytes: stands in for an already-compressed game archive.
with open(os.path.join(GAME, "main.obb"), "wb") as f:
    f.write(rng.randbytes(1_500_000))

with open(os.path.join(GAME, "readme.txt"), "w") as f:
    f.write("TEST GAME DATA\nThis folder stands in for a game's files.\n")

# Highly compressible: the same paragraph over and over.
paragraph = (
    "The quick brown fox jumps over the lazy dog. "
    "Pack my box with five dozen liquor jugs. "
    "How vexingly quick daft zebras jump!\n"
)
with open(os.path.join(GAME, "data", "text_big.txt"), "w") as f:
    f.write(paragraph * 12000)  # about 2 MB

# Partly compressible: blocks of pattern mixed with blocks of noise.
with open(os.path.join(GAME, "data", "blob.bin"), "wb") as f:
    for i in range(64):
        if i % 2 == 0:
            f.write(bytes([i % 251]) * 32768)
        else:
            f.write(rng.randbytes(32768))  # about 2 MB total

with open(os.path.join(GAME, "data", "config.xml"), "w") as f:
    f.write('<?xml version="1.0"?>\n<game><name>Test Game</name>'
            "<version>1.0</version></game>\n")

total = 0
for root, _dirs, files in os.walk(GAME):
    for name in files:
        total += os.path.getsize(os.path.join(root, name))
print(f"test game folder ready: {GAME} ({total} bytes of files)")
