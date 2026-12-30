# Hussarr web and brand

Python 3.10+ builds both locales without a package install. Run from the repository root.

```sh
python3 site/build.py
python3 -m http.server 8127 --bind 127.0.0.1 --directory site/dist
```

Open http://127.0.0.1:8127/ and /hu/. The host only serves static files. Run `python3 site/check.py` after building to check local links and version badges.
For UI checks and social exports install Playwright in a development environment
and set CHROMIUM to a Chromium executable if it is not on PATH.

```sh
python3 site/test.py
python3 site/brand.py
```

- Edit page.html, theme.css and gallery.js for layout and interactions.
- copy.txt has one key, English and Hungarian per line, separated by a vertical bar.
- build.py reads the service lists from both project READMEs and app notices from PRIVACY.md.
  Recheck both outputs when changing their Markdown structure. The web contact omits the private issue tracker.
- Keep the original icon and demo screenshots in docs. Verify no real server data appears.
- brand.html and brand.py render the social kit in artwork. See SOCIAL.md for profile copy.
- Do not link the private repo or distribute a debug build. Update the beta contact section in both languages when a signed public release exists.

## Namecheap deployment

1. Confirm the document root of hussarr.app in cPanel Domains. Back it up including hidden files.
   Keep unrelated domains and email records intact. Map hussarr.com and both www aliases to that root or configure equivalent redirects.
2. Check valid certificates for all four names before changing redirects. Enable HTTPS for hussarr.app.
3. Stage only the contents of a fresh dist directory. Review any existing .htaccess before merging the canonical redirect rules. Preserve certificate validation paths.
   Never upload repository credentials, the source checkout or the debug APK.
4. Verify HTTPS, / and /hu/, images, robots.txt, sitemap.xml, mail links and Ko-fi. Check that
   https://hussarr.com/hu/?test=1 redirects permanently to https://hussarr.app/hu/?test=1.
5. On a failed check restore the previous root and redirect settings. Keep the backup outside the web root.

No tracker, third-party script or web form is included. Check the hosting provider's logging and retention
before describing website data processing. The app privacy text covers Android only.
