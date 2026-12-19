#!/usr/bin/env python3
"""Assert no advertising-ID permission, API, payload key or tracking URL ships in the APK."""
import hashlib
import struct
import subprocess
import sys
import xml.etree.ElementTree as ET
import zipfile
from pathlib import Path

apk, manifest, aapt = map(Path, sys.argv[1:4])
permission = 'com.google.android.gms.permission.AD_ID'
root = ET.parse(manifest).getroot()
permissions = [p.get('{http://schemas.android.com/apk/res/android}name') for p in root.findall('uses-permission')]
assert permission not in permissions, 'AD_ID remains in merged release manifest'
print('PASS merged release manifest: no AD_ID permission')
print('Declared permissions:', ', '.join(permissions))
packaged = subprocess.check_output([str(aapt), 'dump', 'permissions', str(apk)], text=True)
assert permission not in packaged, 'AD_ID remains in packaged manifest'
print('PASS APK manifest: no AD_ID permission')
forbidden = ['AdvertisingIdClient', 'com/google/android/gms/ads/identifier', 'com.google.android.gms.ads.identifier',
             'getAdvertisingIdInfo', 'isLimitAdTrackingEnabled', permission,
             't.controller.plus', '/api/attribution', 'ATTRIBUTION_URL']
# Read the actual DEX string tables, not a source grep or a dependency list.
def strings(data):
    assert data.startswith(b'dex\n'), 'Expected DEX'
    count, offset = struct.unpack_from('<II', data, 0x38)
    for i in range(count):
        pos = struct.unpack_from('<I', data, offset + i * 4)[0]
        while data[pos] & 0x80: pos += 1
        pos += 1
        end = data.index(0, pos)
        yield data[pos:end].decode('utf-8', errors='replace')
with zipfile.ZipFile(apk) as z:
    files = [n for n in z.namelist() if n.endswith('.dex')]
    assert files
    for name in files:
        values = list(strings(z.read(name)))
        for value in values:
            assert value not in ('adid', 'attStatus', 'adid.done', 'clickId', 'clickType'), f'{value} in {name}'
            for token in forbidden:
                assert token not in value, f'{token} in {name}'
        print(f'PASS {name}: inspected {len(values)} DEX strings; no advertising-ID API, payload key or tracking URL')
print('APK SHA256:', hashlib.sha256(apk.read_bytes()).hexdigest())
print('PASS Android built-product privacy assertions')
