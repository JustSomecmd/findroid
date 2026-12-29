"""pictures.py <log> <folder>: takes the pictures out of a run's log, where the tests put them."""
import base64
import collections
import os
import re
import shutil
import sys

log, folder = sys.argv[1:3]
found = collections.OrderedDict()
for line in open(log, errors="replace"):
    part = re.search(r"SHOT (\S+) (\S+)$", line.strip())
    if part:
        found.setdefault(part[1], []).append(part[2])
shutil.rmtree(folder, ignore_errors=True)
os.makedirs(folder)
for name, parts in found.items():
    with open(f"{folder}/{name}.jpg", "wb") as picture:
        picture.write(base64.b64decode("".join(parts)))
