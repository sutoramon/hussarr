"""Check the project links and release metadata used by the site and GitHub."""
import re
from pathlib import Path
from xml.etree import ElementTree

root = Path(__file__).resolve().parent.parent
gradle = (root / "app/build.gradle.kts").read_text(encoding="utf-8")
version = re.search(r'versionName\s*=\s*"([^"]+)"', gradle)
if not version:
    raise SystemExit("Cannot read Android versionName")

errors = []
for doc in [*root.glob("*.md"), root / "site/README.md"]:
    text = doc.read_text(encoding="utf-8")
    if doc.parent == root and doc.name.startswith("README"):
        if f"badge/version-{version[1]}-" not in text:
            errors.append(f"{doc.name} version badge differs from {version[1]}")
    for path in re.findall(r'\]\(([^)#\s]+)|<img src="([^"]+)"', text):
        target = path[0] or path[1]
        if target.startswith(("https://", "http://", "mailto:")):
            continue
        if not (doc.parent / target).exists():
            errors.append(f"{doc.name} links to missing {target}")

ElementTree.parse(root / "docs/banner.svg")
dist = root / "site/dist"
ElementTree.parse(dist / "sitemap.xml")
for page in (dist / "index.html", dist / "hu/index.html"):
    html = page.read_text(encoding="utf-8")
    for link in re.findall(r'(?:src|href)="([^"]+)"', html):
        if link.startswith("#"):
            if html.count(f'id="{link[1:]}"') != 1:
                errors.append(f"{page} has a missing or ambiguous anchor {link}")
        elif not link.startswith(("https://", "mailto:")):
            target = (page.parent / link).resolve()
            if target.is_dir():
                target /= "index.html"
            if not target.is_relative_to(dist) or not target.is_file():
                errors.append(f"{page} links outside the build or to missing {link}")

if errors:
    raise SystemExit("\n".join(errors))
print(f"Verified project links, both website locales and version {version[1]}")
