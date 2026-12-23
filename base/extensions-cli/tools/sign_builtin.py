#!/usr/bin/env python3
# SPDX-License-Identifier: GPL-3.0-only
"""Sign a built-in extension for file import or the built-in-lyrics release channel.

Usage: sign_builtin.py SOURCE_DIRECTORY OUTPUT.zip PRIVATE_KEY.pem
Requires Python cryptography. The private key must stay outside the repository.
The signature authenticates the exact payload ZIP, including manifest, version, script and license.
"""
import io
import json
import sys
import zipfile
from pathlib import Path
from cryptography.hazmat.primitives import hashes, serialization
from cryptography.hazmat.primitives.asymmetric import ec


def archive(files):
    out = io.BytesIO()
    with zipfile.ZipFile(out, 'w', compression=zipfile.ZIP_DEFLATED) as z:
        for name, body in sorted(files.items()):
            info = zipfile.ZipInfo(name, (1980, 1, 1, 0, 0, 0))
            info.compress_type = zipfile.ZIP_DEFLATED
            z.writestr(info, body)
    return out.getvalue()


def main():
    if len(sys.argv) != 4:
        sys.exit(__doc__)
    source, output, keyfile = map(Path, sys.argv[1:])
    manifest = json.loads((source / 'manifest.json').read_text())
    if not manifest['id'].startswith('app.revera.builtin.'):
        sys.exit('Expected a reserved built-in ID')
    names = {'manifest.json', manifest.get('main', 'main.js'), 'LICENSE'}
    if manifest.get('icon'):
        names.add(manifest['icon'])
    if any(Path(name).name != name for name in names):
        sys.exit('Only root-level files are allowed')
    payload = archive({name: (source / name).read_bytes() for name in names})
    key = serialization.load_pem_private_key(keyfile.read_bytes(), password=None)
    if not isinstance(key, ec.EllipticCurvePrivateKey) or key.curve.name != 'secp256r1':
        sys.exit('Expected a P-256 publisher key')
    signature = key.sign(payload, ec.ECDSA(hashes.SHA256()))
    signed = archive({'payload.zip': payload, 'publisher.sig': signature})
    if len(signed) > 2 * 1024 * 1024:
        sys.exit('Package exceeds 2 MiB')
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_bytes(signed)
    print(f"Signed {manifest['id']} {manifest['version']} -> {output}")


if __name__ == '__main__':
    main()
