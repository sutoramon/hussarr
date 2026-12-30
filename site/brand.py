"""Render the existing icon and brand typography for each social format."""
from os import environ
from pathlib import Path
from shutil import which, copyfile
from playwright.sync_api import sync_playwright

base = Path(__file__).resolve().parent
output = base / 'artwork'
output.mkdir(exist_ok=True)
copyfile(base.parent / 'docs/icon.png', output / 'avatar.png')

formats = {'x-bluesky': (1500, 500), 'youtube': (2560, 1440),
           'reddit': (1920, 384), 'instagram': (1080, 1080),
           'discord': (960, 540), 'preview': (1200, 630)}
with sync_playwright() as playwright:
    browser = playwright.chromium.launch(executable_path=environ.get('CHROMIUM') or which('chromium'))
    for name, (width, height) in formats.items():
        page = browser.new_page(viewport={'width': width, 'height': height})
        page.goto((base / 'brand.html').as_uri())
        page.screenshot(path=output / f'{name}.png')
        page.close()
    browser.close()
