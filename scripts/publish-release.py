import hashlib
import json
import os
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

tag = os.environ['CI_COMMIT_TAG']
name = 'VyperiaPhoneCloner-' + tag + '.apk'
apk = Path('releases') / name
checksum = apk.with_suffix('.apk.sha256')
actual = hashlib.sha256(apk.read_bytes()).hexdigest()
if checksum.read_text().split()[0] != actual:
    raise SystemExit('APK checksum mismatch')
base = os.environ['CI_PROJECT_URL']
notes = Path('RELEASE_NOTES.md').read_text()
payload = {
    'name': 'Vyperia Phone Cloner ' + tag,
    'tag_name': tag,
    'description': notes,
    'assets': {'links': [
        {'name': name, 'url': base + '/-/raw/' + tag + '/releases/' + name + '?inline=false', 'direct_asset_path': '/VyperiaPhoneCloner.apk', 'link_type': 'package'},
        {'name': name + '.sha256', 'url': base + '/-/raw/' + tag + '/releases/' + name + '.sha256?inline=false', 'direct_asset_path': '/SHA256.txt', 'link_type': 'other'}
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
    payload.pop('tag_name')
    request = urllib.request.Request(endpoint + '/' + urllib.parse.quote(tag, safe=''), data=json.dumps(payload).encode(), headers=headers, method='PUT')
    with urllib.request.urlopen(request) as result:
        release = json.load(result)
print(release['_links']['self'])
