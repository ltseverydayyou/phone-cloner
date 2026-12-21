import os
import shutil
import subprocess
import urllib.request
import zipfile
from pathlib import Path

sdk = Path(os.environ['ANDROID_HOME']).resolve()
sdk.mkdir(parents=True, exist_ok=True)
manager = sdk / 'cmdline-tools' / '19.0' / 'bin' / 'sdkmanager'
if not manager.exists():
    archive = sdk / 'tools.zip'
    urllib.request.urlretrieve('https://dl.google.com/android/repository/commandlinetools-linux-13114758_latest.zip', archive)
    with zipfile.ZipFile(archive) as bundle:
        bundle.extractall(sdk / 'unpack')
    manager.parent.parent.parent.mkdir(parents=True, exist_ok=True)
    shutil.move(str(sdk / 'unpack' / 'cmdline-tools'), str(manager.parent.parent))
    for executable in manager.parent.iterdir():
        executable.chmod(0o755)
    archive.unlink()
proc = subprocess.run([str(manager), '--sdk_root=' + str(sdk), 'platforms;android-36', 'build-tools;36.0.0', 'platform-tools'], input=b'y\n' * 200, check=True)
platform = sdk / 'platforms' / 'android-36'
nested = platform / 'android-36'
if nested.is_dir() and not (platform / 'android.jar').exists():
    for item in nested.iterdir():
        shutil.move(str(item), str(platform / item.name))
    nested.rmdir()
Path('local.properties').write_text('sdk.dir=' + str(sdk) + '\n')
