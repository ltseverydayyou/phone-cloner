import hashlib
import base64
import json
import os
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

tag = os.environ.get('RELEASE_TAG') or os.environ.get('CI_COMMIT_TAG')
if not tag or not __import__('re').fullmatch(r'v[0-9]+\.[0-9]+\.[0-9]+', tag):
    raise SystemExit('Set RELEASE_TAG to the version being released')
name = 'VyperiaPhoneCloner-' + tag + '.apk'
apk = Path('releases') / name
apk.write_bytes(base64.b64decode(apk.with_suffix('.apk.b64').read_text(), validate=False))
checksum = apk.with_suffix('.apk.sha256')
actual = hashlib.sha256(apk.read_bytes()).hexdigest()
if checksum.read_text().split()[0] != actual:
    raise SystemExit('APK checksum mismatch')
base = os.environ['CI_PROJECT_URL']
api = os.environ['CI_API_V4_URL'] + '/projects/' + os.environ['CI_PROJECT_ID']
package = api + '/packages/generic/phone-cloner/' + tag[1:] + '/'
for item in [apk, checksum]:
    request = urllib.request.Request(package + item.name, data=item.read_bytes(), headers={'JOB-TOKEN': os.environ['CI_JOB_TOKEN'], 'Content-Type': 'application/octet-stream'}, method='PUT')
    with urllib.request.urlopen(request) as result:
        if result.status != 201:
            raise SystemExit('Package upload failed')
notes = Path('RELEASE_NOTES.md').read_text()
payload = {
    'name': 'Vyperia Phone Cloner ' + tag,
    'tag_name': tag,
    'ref': os.environ['CI_COMMIT_SHA'],
    'description': notes,
    'assets': {'links': [
        {'name': name, 'url': package + name, 'direct_asset_path': '/VyperiaPhoneCloner.apk', 'link_type': 'package'},
        {'name': name + '.sha256', 'url': package + name + '.sha256', 'direct_asset_path': '/SHA256.txt', 'link_type': 'other'}
    ]}
}
endpoint = os.environ['CI_API_V4_URL'] + '/projects/' + os.environ['CI_PROJECT_ID'] + '/releases'
headers = {'JOB-TOKEN': os.environ['CI_JOB_TOKEN'], 'Content-Type': 'application/json'}
request = urllib.request.Request(endpoint, data=json.dumps(payload).encode(), headers=headers, method='POST')
try:
    with urllib.request.urlopen(request) as result:
        release = json.load(result)
except urllib.error.HTTPError as error:
    if error.code != 409:
        raise
    payload = {'name': payload['name'], 'description': payload['description']}
    request = urllib.request.Request(endpoint + '/' + urllib.parse.quote(tag, safe=''), data=json.dumps(payload).encode(), headers=headers, method='PUT')
    with urllib.request.urlopen(request) as result:
        release = json.load(result)
print(release['_links']['self'])
