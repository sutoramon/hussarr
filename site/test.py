"""Run after build.py with Playwright and Chromium installed."""
from os import environ
from pathlib import Path
from shutil import which
from playwright.sync_api import sync_playwright

root = Path(__file__).resolve().parent / 'dist'
with sync_playwright() as playwright:
    browser = playwright.chromium.launch(executable_path=environ.get('CHROMIUM') or which('chromium'))
    for lang in ['en', 'hu']:
        for width in [320, 390, 768, 1366]:
            page = browser.new_page(viewport={'width': width, 'height': 850})
            errors = []
            page.on('pageerror', lambda error: errors.append(str(error)))
            page.goto((root / ('hu/' if lang == 'hu' else '') / 'index.html').as_uri())
            assert page.locator('html').get_attribute('lang') == lang
            assert page.evaluate('document.documentElement.scrollWidth <= innerWidth'), (width,lang)
            assert page.locator('#integrations details').count() == 15
            assert page.locator('a[href="https://ko-fi.com/hussarr"]').count() == 1
            for link in page.locator('a[href^="#"]').all():
                assert page.locator(link.get_attribute('href')).count() == 1
            github = page.locator('a[href="https://github.com/sutoramon/hussarr"]')
            assert github.count() == 1 and github.is_visible()
            apk = page.locator('#get a[href$=".apk"]')
            assert apk.count() == 1 and apk.is_visible()
            assert apk.get_attribute('href').startswith('https://github.com/sutoramon/hussarr/releases/download/')
            assert page.locator('#get a[href*="/releases/tag/"]').count() == 1
            buttons = page.locator('.choices button')
            assert buttons.count() == 6
            for index, button in enumerate(buttons.all()):
                button.click()
                assert button.get_attribute('aria-pressed') == 'true'
                expected = button.get_attribute('data-shot') + '.png'
                page.wait_for_function("""name => {
                    const image = document.querySelector('#screen')
                    return image.complete && image.naturalWidth > 0 &&
                        image.currentSrc.endsWith('/' + name)
                }""", arg=expected, timeout=5000)
                assert page.locator('#captions p').nth(index).is_visible()
                assert page.locator('#captions p:visible').count() == 1
            for summary in page.locator('summary').all():
                summary.click()
            assert page.locator('details[open]').count() == 19
            assert page.evaluate("document.documentElement.scrollWidth <= innerWidth"), (width,lang)
            assert page.locator('.lang').get_attribute('href') == ('../' if lang == 'hu' else 'hu/')
            assert not errors, errors
            page.close()
    browser.close()
    print('Passed in both languages at four widths')
