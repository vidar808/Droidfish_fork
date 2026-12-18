"""The documentation must not send a reader to a page or heading that is not there."""
from pathlib import Path
import re
import subprocess

ROOT = Path(__file__).resolve().parents[2]
# Markdown links and images, and HTML src/href, without links to other sites
LINK = re.compile(r'\]\(\s*<?([^)>\s]+)>?(?:\s+"[^"]*")?\s*\)|(?:src|href)="([^"]+)"')
FENCE = re.compile(r"^(```|~~~).*?^\1", re.S | re.M)
SKIP = ("/src/main/cpp/",)   # Files of other projects


def documents():
    # New pages count before they are committed; ignored files do not
    files = subprocess.run(["git", "-C", str(ROOT), "ls-files", "--cached", "--others",
                            "--exclude-standard", "*.md"], check=True,
                           capture_output=True, text=True).stdout.split("\n")
    return [ROOT / f for f in files if f and (ROOT / f).is_file()
            and not any(part in f for part in SKIP)]


def anchors(path):
    """The anchors GitHub gives the headings of a Markdown file."""
    found, seen = set(), {}
    for line in FENCE.sub("", path.read_text(encoding="utf-8")).splitlines():
        heading = re.match(r"#{1,6}\s+(.*?)\s*#*\s*$", line)
        if not heading:
            continue
        text = re.sub(r"\[([^\]]*)\]\([^)]*\)", r"\1", heading.group(1))   # Link text only
        text = re.sub(r"[`*_]|<[^>]+>", "", text).strip().lower()
        slug = re.sub(r"[^\w\- ]", "", text).replace(" ", "-")
        count = seen.get(slug, 0)
        seen[slug] = count + 1
        found.add(slug if not count else f"{slug}-{count}")
    return found | set(re.findall(r'<a (?:name|id)="([^"]+)"', path.read_text(encoding="utf-8")))


def broken_links():
    broken = []
    for doc in documents():
        text = FENCE.sub("", doc.read_text(encoding="utf-8"))
        text = re.sub(r"`[^`\n]*`", "", text)          # Code is not a link
        for match in LINK.finditer(text):
            target = match.group(1) or match.group(2)
            if re.match(r"[a-z][a-z0-9+.-]*:|//", target, re.I):
                continue
            file, _, anchor = target.partition("#")
            dest = (doc.parent / file).resolve() if file else doc
            where = f"{doc.relative_to(ROOT)}: {target}"
            if not dest.exists():
                broken.append(where + " (no such file)")
            elif anchor and dest.suffix == ".md" and anchor.lower() not in anchors(dest):
                broken.append(where + " (no such heading)")
    return broken


def test_links_in_the_documentation_lead_somewhere():
    assert broken_links() == []


def test_every_guide_page_is_listed_on_the_documentation_home_page():
    home = (ROOT / "docs/README.md").read_text(encoding="utf-8")
    pages = sorted(p.relative_to(ROOT / "docs").as_posix()
                   for folder in ("guide", "reference", "development")
                   for p in (ROOT / "docs" / folder).glob("*.md"))
    assert pages and [p for p in pages if f"({p})" not in home and f"({p}#" not in home] == []
