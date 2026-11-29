"""Create zip fixtures for unzip_test.cpp: python3 make_zip_fixtures.py <dir>"""
import io, os, sys, zipfile

out = sys.argv[1]
os.makedirs(out, exist_ok=True)

with zipfile.ZipFile(os.path.join(out, "ok.zip"), "w") as z:
    z.writestr(zipfile.ZipInfo("dir/"), b"")                                   # directory entry
    z.writestr("dir/stored.txt", b"stored payload\n", compress_type=zipfile.ZIP_STORED)
    z.writestr("dir/sub/deflated.bin", bytes(range(256)) * 4096, compress_type=zipfile.ZIP_DEFLATED)
    z.writestr("empty.txt", b"", compress_type=zipfile.ZIP_DEFLATED)

inner = io.BytesIO()                                                           # pack-style: zip of zips
with zipfile.ZipFile(inner, "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("truck.truck", b"title\n")
with zipfile.ZipFile(os.path.join(out, "pack.zip"), "w", zipfile.ZIP_DEFLATED) as z:
    z.writestr("CarA.zip", inner.getvalue())
    z.writestr("CarB.zip", inner.getvalue())

with zipfile.ZipFile(os.path.join(out, "evil.zip"), "w") as z:
    z.writestr("../evil.txt", b"escape attempt")

with zipfile.ZipFile(os.path.join(out, "corrupt.zip"), "w") as z:              # flip a data byte
    z.writestr("data.txt", b"A" * 1000, compress_type=zipfile.ZIP_STORED)
raw = bytearray(open(os.path.join(out, "corrupt.zip"), "rb").read())
raw[raw.index(b"A" * 1000) + 500] ^= 0xFF
open(os.path.join(out, "corrupt.zip"), "wb").write(raw)

open(os.path.join(out, "notazip.zip"), "wb").write(b"this is not a zip file")
