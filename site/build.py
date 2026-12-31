"""Build the English and Hungarian Namecheap site with Python 3.10+."""
from html import escape
from pathlib import Path
from shutil import copyfile
from string import Template

HERE = Path(__file__).resolve().parent
ROOT = HERE.parent
OUT = HERE / 'dist'
SHOTS = ['dashboard', 'unraid', 'downloads', 'library', 'movie', 'photos']
ORIGIN = 'https://hussarr.app'
CONTACT = 'sramondev@gmail.com'


def source(name):
    return (ROOT / name).read_text(encoding='utf-8')


def policy(hu):
    parts = source('PRIVACY.md').split('\n---\n')
    english, hungarian = parts
    lines = (hungarian if hu else english).splitlines()
    html = []
    for line in lines[1:]:
        if not line:
            continue
        if line.startswith('## '):
            html.append(f'<h3>{escape(line[3:])}</h3>')
        elif 'mailto:' in line:
            html.append(f'<p><a href="mailto:{CONTACT}">{CONTACT}</a></p>')
        else:
            html.append('<p>' + escape(line.split(' · [')[0]) + '</p>')
    return '\n'.join(html)


def integrations(hu):
    if hu:
        rows = [line[4:].split(':** ', 1) for line in source('README.hu.md').splitlines()
                if line.startswith('- **') and ':** ' in line]
    else:
        rows = [line.strip('| ').split(' | ') for line in source('README.md').splitlines()
                if line.startswith('| ')][2:]
    if len(rows) != 15:
        raise ValueError('Check service lists in both READMEs')
    return '\n'.join(f'<details><summary>{escape(name)}</summary><p>{escape(body)}</p></details>'
                     for name, body in rows)


def render(hu):
    def tr(en, mag):
        return mag if hu else en

    lang = tr('en', 'hu')
    url = tr('/', '/hu/')
    labels = tr(['Home', 'Unraid', 'Downloads', 'Library', 'Movie', 'Photos'],
                ['Kezdőlap', 'Unraid', 'Letöltések', 'Könyvtár', 'Film', 'Fotók'])
    data = dict(lang=lang, other=tr('HU', 'EN'), switch=tr('Magyar', 'English'),
                prefix=tr('', '../'), alt=tr('hu/', '../'), origin=ORIGIN, url=url,
                email=CONTACT, services=integrations(hu), privacy=policy(hu),
                gallery=''.join(f'<button type="button" aria-pressed="{str(i == 0).lower()}" '
                                f'data-shot="{shot}">{labels[i]}</button>'
                                for i, shot in enumerate(SHOTS)),
                home=labels[0])
    for line in source('site/copy.txt').splitlines():
        if line:
            key, en, mag = line.split('|')
            data[key] = tr(en, mag)
    html = Template(source('site/page.html')).substitute(data)
    target = OUT / url.strip('/')
    target.mkdir(exist_ok=True, parents=True)
    (target / 'index.html').write_text(html, encoding='utf-8')


def build():
    for hu in (False, True):
        render(hu)
    for name in ['icon', *SHOTS]:
        copyfile(ROOT / 'docs' / (name + '.png'), OUT / (name + '.png'))
    for name in ['theme.css', 'gallery.js', '.htaccess']:
        copyfile(HERE / name, OUT / name)
    (OUT / 'robots.txt').write_text('User-agent: *\nAllow: /\nSitemap: ' + ORIGIN + '/sitemap.xml\n')
    pages = ''.join(f'<url><loc>{ORIGIN}{url}</loc></url>' for url in ['/', '/hu/'])
    (OUT / 'sitemap.xml').write_text(f'<urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">{pages}</urlset>')


if __name__ == '__main__':
    build()
