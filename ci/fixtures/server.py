"""A small fake library for the device tests.

It behaves like the libraries people really add, including the awkward parts: slow connections,
large covers, logins, redirects, locked books, and websites that have no catalog at all.

Every new connection and every answer is delayed, and the bandwidth is limited, to act like a phone
on a mediocre connection. Usage: server.py [port] [--fast]
"""
import base64
import html
import io
import random
import sys
import threading
import time
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import parse_qs, urlparse

from PIL import Image, ImageDraw

from books import alice_epub, locked_ticket, sample_pdf

PORT = int(sys.argv[1]) if len(sys.argv) > 1 and sys.argv[1].isdigit() else 8099
FAST = "--fast" in sys.argv

CONNECT_DELAY = 0 if FAST else 0.30  # connecting, plus the handshake of a secure connection
ANSWER_DELAY = 0 if FAST else 0.12  # one trip to the server and back
BYTES_PER_SECOND = 0 if FAST else 600_000  # about 5 Mbit/s, shared by all connections

BOOKS = 200
PAGE_SIZE = 25
ATOM = "application/atom+xml;profile=opds-catalog"

random.seed(1)
WORDS = "River Garden Winter Silver Hidden Paper Northern Quiet Copper Lantern Summer Glass".split()
TITLES = [f"The {random.choice(WORDS)} {random.choice(WORDS)} {n}" for n in range(1, BOOKS + 1)]

bandwidth = threading.Lock()
covers = {}


def cover(number, size):
    """Covers are always this pink, so a test can see on a screenshot which ones have loaded."""
    key = (number, size)
    if key not in covers:
        width, height = {"L": (800, 1200), "S": (120, 180)}[size]
        noise = Image.effect_noise((width, height), 28).convert("RGB")
        image = Image.blend(Image.new("RGB", (width, height), (235, 20, 130)), noise, 0.12)
        ImageDraw.Draw(image).text((width // 8, height // 8), TITLES[number - 1], fill="white")
        out = io.BytesIO()
        image.save(out, "JPEG", quality=88)
        covers[key] = out.getvalue()
    return covers[key]


def feed(title, body, links=""):
    return f"""<?xml version="1.0" encoding="utf-8"?>
<feed xmlns="http://www.w3.org/2005/Atom" xmlns:opds="http://opds-spec.org/2010/catalog">
<title>{html.escape(title)}</title><id>{html.escape(title)}</id>
<link rel="search" type="{ATOM}" href="/opds/search?q={{searchTerms}}"/>{links}{body}</feed>"""


def folder(title, href, about):
    return f"""<entry><title>{title}</title><content type="text">{about}</content>
<link rel="subsection" type="{ATOM}" href="{href}"/></entry>"""


def book(number):
    kind = "pdf" if number % 5 == 0 else "epub"
    media = {"pdf": "application/pdf", "epub": "application/epub+zip"}[kind]
    return f"""<entry><title>{TITLES[number - 1]}</title><author><name>Author {number % 17}</name></author>
<summary>A made-up book for testing. It has a short description, like most books in a library.</summary>
<link rel="http://opds-spec.org/image" type="image/jpeg" href="/covers/L/{number}.jpg"/>
<link rel="http://opds-spec.org/image/thumbnail" type="image/jpeg" href="/covers/S/{number}.jpg"/>
<link rel="http://opds-spec.org/acquisition/open-access" type="{media}" href="/files/sample.{kind}?n={number}"/>
</entry>"""


def listing(title, path, numbers, page):
    shown = numbers[(page - 1) * PAGE_SIZE:page * PAGE_SIZE]
    joiner = "&amp;" if "?" in path else "?"
    more = page * PAGE_SIZE < len(numbers)
    link = f'<link rel="next" type="{ATOM}" href="{path}{joiner}page={page + 1}"/>' if more else ""
    return feed(title, "".join(map(book, shown)), link)


SITE_STYLE = "<meta name=viewport content='width=device-width'><style>body{font:18px sans-serif;margin:24px}a{display:block;padding:14px 0}</style>"

SITE_HOME = f"""<!DOCTYPE html><html><head><title>Corner Bookshop</title>{SITE_STYLE}</head><body>
<h1>Corner Bookshop</h1><p>A website with books and no catalog.</p>
<a href="/site/login">Sign in</a>
<a href="/site/get/epub">Download Alice (EPUB)</a>
<a href="/site/get/pdf">Download the manual (PDF)</a>
<a href="/site/members/book.epub">Members' copy (EPUB)</a>
<a href="#" id="blob">Made in the page (EPUB)</a>
<a href="/site/locked">The Locked Novel</a>
<a href="/site/locked-no-reader">The Sealed Novel</a>
<a href="/site/voyage/1.epub">Voyage 1 (EPUB)</a>
<a href="/site/voyage/2.epub">Voyage 2 (EPUB)</a>
<a href="/site/voyage/3.epub">Voyage 3 (EPUB)</a>
<a href="/site/checked/book.epub">After a check (EPUB)</a>
<a href="/site/popup" target="_blank">Open in a new window</a>
<script>
document.getElementById('blob').onclick = async e => {{
  e.preventDefault();
  const data = await (await fetch('/files/sample.epub?blob')).blob();
  const a = document.createElement('a');
  a.href = URL.createObjectURL(data); a.download = 'made-in-page.epub'; a.click();
  URL.revokeObjectURL(a.href);
}};
</script></body></html>"""


def page(title, body):
    return f"<!DOCTYPE html><html><head><title>{title}</title>{SITE_STYLE}</head><body><h1>{title}</h1>{body}</body></html>"


class Handler(BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def setup(self):
        super().setup()
        time.sleep(CONNECT_DELAY)

    def log_message(self, format, *args):
        print(f"{time.time():.3f} {self.client_address[1]} {format % args}", flush=True)

    def answer(self, body, media="text/html; charset=utf-8", status=200, headers=()):
        data = body.encode() if isinstance(body, str) else body
        time.sleep(ANSWER_DELAY)
        self.send_response(status)
        self.send_header("Content-Type", media)
        self.send_header("Content-Length", str(len(data)))
        for name, value in headers:
            self.send_header(name, value)
        self.end_headers()
        if self.command == "HEAD":
            return
        for start in range(0, len(data), 16384):
            part = data[start:start + 16384]
            if BYTES_PER_SECOND:
                with bandwidth:
                    time.sleep(len(part) / BYTES_PER_SECOND)
            self.wfile.write(part)

    do_HEAD = lambda self: self.do_GET()

    def do_GET(self):
        try:
            self.route()
        except (BrokenPipeError, ConnectionResetError):
            self.close_connection = True

    def route(self):
        url = urlparse(self.path)
        if self.server.server_port != PORT and not url.path.startswith(("/site", "/files")):
            return self.answer(page("Not found", ""), status=404)
        query = {k: v[0] for k, v in parse_qs(url.query).items()}
        path, number = url.path, int(query.get("page", 1))
        everything = list(range(1, BOOKS + 1))
        epub, pdf = "application/epub+zip", "application/pdf"

        if path in ("/opds", "/opds/"):
            return self.answer(feed("Test Library", "".join([
                folder("Popular books", "/opds/popular", "What people read most."),
                folder("New books", "/opds/new", "Added this month."),
                *[folder(f"Subject {n}", f"/opds/subject/{n}", "Books about this subject.") for n in range(1, 40)],
            ])), ATOM)
        if path == "/opds/popular":
            return self.answer(listing("Popular books", path, everything, number), ATOM)
        if path == "/opds/new" or path.startswith("/opds/subject/"):
            return self.answer(listing("New books", path, everything[::-1], number), ATOM)
        if path == "/opds/search":
            words = query.get("q", "").lower()
            found = [n for n in everything if words in TITLES[n - 1].lower()]
            return self.answer(listing("Results", f"{path}?q={words}", found, number), ATOM)
        if path.startswith("/covers/"):
            _, _, size, name = path.split("/")
            return self.answer(cover(int(name.split(".")[0]), size), "image/jpeg")
        if path == "/files/sample.epub":
            return self.answer(alice_epub(), epub)
        if path == "/files/sample.pdf":
            return self.answer(sample_pdf(), pdf)

        # A library that wants a password.
        if path.startswith("/private/opds"):
            wanted = "Basic " + base64.b64encode(b"reader:books").decode()
            if self.headers.get("Authorization") != wanted:
                return self.answer(page("Sign in", ""), status=401, headers=[("WWW-Authenticate", 'Basic realm="Private"')])
            return self.answer(feed("Private Library", book(1) + book(2)), ATOM)

        # A website without a catalog.
        cookie = self.headers.get("Cookie", "")
        if path in ("/site", "/site/"):
            return self.answer(SITE_HOME)
        if path == "/site/login":
            return self.answer(page("Signed in", '<a href="/site/">Back to the shop</a>'), headers=[("Set-Cookie", "member=yes; Path=/site")])
        if path == "/site/get/epub":
            return self.answer(alice_epub(), "application/octet-stream", headers=[("Content-Disposition", 'attachment; filename="alice.epub"')])
        if path == "/site/get/pdf":
            return self.answer(sample_pdf(), pdf, headers=[("Content-Disposition", 'attachment; filename="manual.pdf"')])
        if path == "/site/members/book.epub":
            # Members are sent on to the file. Everyone else gets the login page, named like a book.
            if "member=yes" in cookie:
                return self.answer("", status=302, headers=[("Location", "/site/files/members.epub")])
            return self.answer(page("Please sign in", ""), epub, headers=[("Content-Disposition", 'attachment; filename="book.epub"')])
        if path == "/site/files/members.epub":
            ok = "member=yes" in cookie and "/site" in self.headers.get("Referer", "")
            return self.answer(alice_epub("Members' Alice"), epub) if ok else self.answer("No", status=403)
        if path == "/site/locked":
            return self.answer(page("The Locked Novel", '<a href="/site/ticket">Download for Adobe Digital Editions</a><a href="/site/reader">Read online</a>'))
        if path == "/site/locked-no-reader":
            return self.answer(page("The Sealed Novel", '<a href="/site/ticket">Download for Adobe Digital Editions</a>'))
        if path == "/site/ticket":
            return self.answer(locked_ticket(), "application/vnd.adobe.adept+xml", headers=[("Content-Disposition", 'attachment; filename="novel.acsm"')])
        if path == "/site/reader":
            return self.answer(page("Shop Reader", "<p>Chapter 1. This is the website's own reader.</p>"))
        if path.startswith("/site/voyage/"):
            number = int(path[-6])
            title = f"The-{('First', 'Second', 'Third')[number - 1]}-Voyage"
            return self.answer(alice_epub(title, "The Voyages", number), epub, headers=[("Content-Disposition", f'attachment; filename="{title}.epub"')])
        if path == "/site/checked/book.epub":
            # Asks whether you're human. After that, it still only gives the file to a real browser,
            # which always says which language it wants.
            if "human=yes" not in cookie:
                return self.answer(page("One moment", """<p>Show that you're human to go on.</p>
<button onclick="document.cookie='human=yes; path=/site'; location.reload()">I am human</button>"""), status=403)
            if not self.headers.get("Accept-Language"):
                return self.answer(page("Refused", ""), status=403)
            return self.answer(alice_epub("Checked Alice"), epub, headers=[("Content-Disposition", 'attachment; filename="checked.epub"')])
        if path == "/site/popup":
            return self.answer(page("Second window", "<p>Opened in the same place.</p>"))
        return self.answer(page("Not found", ""), status=404)


if __name__ == "__main__":
    for n in range(1, 60):
        cover(n, "L"), cover(n, "S")
    print("cover sizes", len(cover(1, "L")), len(cover(1, "S")), flush=True)
    # The second address only has the website, without a catalog anywhere on it.
    for port in (PORT, PORT - 1):
        server = ThreadingHTTPServer(("0.0.0.0", port), Handler)
        server.daemon_threads = True
        threading.Thread(target=server.serve_forever).start()
