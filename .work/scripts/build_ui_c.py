"""Render the Scheme C visual-refresh plates from HTML/CSS.

The six screens live in ``ui-prototypes`` as ordinary HTML and share
``screen.css``. A local Chrome or Edge installation renders each page at
2x into the 2400 x 1680 PNGs embedded by the SRS builders. No browser
automation service, package install or network access is required.
"""
from pathlib import Path
import shutil
import subprocess
import tempfile

from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
SRC = HERE / 'ui-prototypes'
ASSETS = HERE / 'assets'
SUBMISSION = ROOT / 'submission' / 'srs' / 'assets'
SOURCE_OUT = ROOT / 'submission' / 'srs' / 'ui-prototypes'
NAMES = ['ui01-search', 'ui02-review', 'ui03-payment', 'ui04-orders', 'ui05-refund', 'ui06-admin']
SIZE = (1200, 840)
SCALE = 2

BROWSERS = [
    Path(r'C:\Program Files\Google\Chrome\Application\chrome.exe'),
    Path(r'C:\Program Files (x86)\Google\Chrome\Application\chrome.exe'),
    Path(r'C:\Program Files\Microsoft\Edge\Application\msedge.exe'),
    Path(r'C:\Program Files (x86)\Microsoft\Edge\Application\msedge.exe'),
]


def browser():
    for candidate in BROWSERS:
        if candidate.is_file():
            return candidate
    raise RuntimeError('Chrome or Edge was not found in a standard installation path.')


def render(name, chrome):
    html = (SRC / f'{name}.html').resolve()
    png = (ASSETS / f'{name}.png').resolve()
    png.parent.mkdir(parents=True, exist_ok=True)
    with tempfile.TemporaryDirectory(prefix='rail-ui-') as profile:
        command = [
            str(chrome),
            '--headless=new',
            '--disable-gpu',
            '--hide-scrollbars',
            '--no-first-run',
            '--no-default-browser-check',
            f'--user-data-dir={Path(profile).resolve()}',
            f'--force-device-scale-factor={SCALE}',
            f'--window-size={SIZE[0]},{SIZE[1]}',
            '--virtual-time-budget=1500',
            f'--screenshot={png}',
            html.as_uri(),
        ]
        result = subprocess.run(command, capture_output=True, text=True, timeout=90)
    if not png.is_file():
        detail = (result.stderr or result.stdout or '').strip()
        raise RuntimeError(f'{name}: browser did not write {png.name}. {detail}')
    with Image.open(png) as image:
        if image.size != (SIZE[0] * SCALE, SIZE[1] * SCALE):
            raise RuntimeError(f'{name}: unexpected image size {image.size}')


def main():
    chrome = browser()
    SUBMISSION.mkdir(parents=True, exist_ok=True)
    SOURCE_OUT.mkdir(parents=True, exist_ok=True)
    for name in NAMES:
        render(name, chrome)
        shutil.copy2(ASSETS / f'{name}.png', SUBMISSION / f'{name}.png')
        shutil.copy2(SRC / f'{name}.html', SOURCE_OUT / f'{name}.html')
        print(f'{name}: 2400 x 1680')
    shutil.copy2(SRC / 'screen.css', SOURCE_OUT / 'screen.css')
    shutil.copy2(SRC / 'README.md', SOURCE_OUT / 'README.md')
    print('Rendered six HTML/CSS plates; synced PNGs and sources to submission/srs.')


if __name__ == '__main__':
    main()
