"""Makes the books that the fake library offers."""
import io
import re
import zipfile
from functools import lru_cache
from html import escape
from pathlib import Path

ALICE = Path(__file__).with_name("alice.txt")


def chapters():
    text = ALICE.read_text(encoding="utf-8")
    for part in re.split(r"^CHAPTER ", text, flags=re.M)[1:]:
        number, title, body = re.match(r"(\w+)\.\n(.+?)\n(.*)", part, re.S).groups()
        paragraphs = [" ".join(p.split()) for p in re.split(r"\n\s*\n", body)]
        yield f"{number}. {title}", [p for p in paragraphs if p]


@lru_cache
def alice_epub(title="Alice's Adventures in Wonderland", series=None, number=1):
    # The way that Calibre writes it, which most files with a series have.
    about_series = f'<meta name="calibre:series" content="{escape(series)}"/><meta name="calibre:series_index" content="{number}"/>' if series else ""
    out = io.BytesIO()
    items = list(chapters())
    with zipfile.ZipFile(out, "w", zipfile.ZIP_DEFLATED) as book:
        book.writestr("mimetype", "application/epub+zip", zipfile.ZIP_STORED)
        book.writestr("META-INF/container.xml", """<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container"><rootfiles>
<rootfile full-path="book.opf" media-type="application/oebps-package+xml"/></rootfiles></container>""")
        names = [f"c{n}" for n in range(1, len(items) + 1)]
        manifest = "".join(f'<item id="{n}" href="{n}.xhtml" media-type="application/xhtml+xml"/>' for n in names)
        spine = "".join(f'<itemref idref="{n}"/>' for n in names)
        book.writestr("book.opf", f"""<?xml version="1.0"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
<metadata xmlns:dc="http://purl.org/dc/elements/1.1/"><dc:identifier id="id">{escape(title)}</dc:identifier>
<dc:title>{escape(title)}</dc:title><dc:creator>Lewis Carroll</dc:creator><dc:language>en</dc:language>{about_series}</metadata>
<manifest><item id="nav" href="nav.xhtml" properties="nav" media-type="application/xhtml+xml"/>{manifest}</manifest>
<spine>{spine}</spine></package>""")
        toc = "".join(f'<li><a href="{n}.xhtml">{escape(t)}</a></li>' for n, (t, _) in zip(names, items))
        book.writestr("nav.xhtml", f"""<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<head><title>Contents</title></head><body><nav epub:type="toc"><ol>{toc}</ol></nav></body></html>""")
        for name, (heading, paragraphs) in zip(names, items):
            body = "".join(f"<p>{escape(p)}</p>" for p in paragraphs)
            book.writestr(f"{name}.xhtml", f"""<html xmlns="http://www.w3.org/1999/xhtml" xml:lang="en">
<head><title>{escape(heading)}</title></head><body><h1>{escape(heading)}</h1>{body}</body></html>""")
    return out.getvalue()


@lru_cache
def sample_pdf(pages=30):
    """A plain PDF with real text and an outline, written by hand to avoid another dependency."""
    lines = [p for _, paragraphs in chapters() for p in paragraphs]
    text = " ".join(lines).encode("ascii", "ignore").decode()
    words, objects = text.split(), {}
    first_page = 10
    kids = " ".join(f"{first_page + 2 * n} 0 R" for n in range(pages))
    objects[1] = "<< /Type /Catalog /Pages 2 0 R /Outlines 4 0 R >>"
    objects[2] = f"<< /Type /Pages /Kids [{kids}] /Count {pages} >>"
    objects[3] = "<< /Type /Font /Subtype /Type1 /BaseFont /Times-Roman >>"
    objects[4] = "<< /Type /Outlines /First 5 0 R /Last 6 0 R /Count 2 >>"
    objects[5] = f"<< /Title (Beginning) /Parent 4 0 R /Next 6 0 R /Dest [{first_page} 0 R /Fit] >>"
    objects[6] = f"<< /Title (Middle part) /Parent 4 0 R /Prev 5 0 R /Dest [{first_page + pages} 0 R /Fit] >>"
    for n in range(pages):
        rows = [f"BT /F1 20 Tf 60 720 Td (The Manual, page {n + 1}) Tj ET"]
        for row in range(34):
            line = " ".join(words[(n * 34 + row) * 12:(n * 34 + row + 1) * 12])
            line = line.replace("\\", "").replace("(", "\\(").replace(")", "\\)")
            rows.append(f"BT /F1 12 Tf 60 {680 - row * 18} Td ({line}) Tj ET")
        stream = "\n".join(rows)
        objects[first_page + 2 * n] = f"<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 792] /Resources << /Font << /F1 3 0 R >> >> /Contents {first_page + 2 * n + 1} 0 R >>"
        objects[first_page + 2 * n + 1] = f"<< /Length {len(stream)} >>\nstream\n{stream}\nendstream"
    out, offsets = "%PDF-1.4\n", {}
    for number in sorted(objects):
        offsets[number] = len(out)
        out += f"{number} 0 obj\n{objects[number]}\nendobj\n"
    start, size = len(out), max(objects) + 1
    out += f"xref\n0 {size}\n0000000000 65535 f \n"
    for number in range(1, size):
        out += f"{offsets[number]:010d} 00000 n \n" if number in offsets else "0000000000 00000 f \n"
    return (out + f"trailer\n<< /Size {size} /Root 1 0 R >>\nstartxref\n{start}\n%%EOF").encode("latin-1")


def locked_ticket():
    return '<?xml version="1.0"?><fulfillmentToken xmlns="http://ns.adobe.com/adept" fulfillmentType="buy"/>'
