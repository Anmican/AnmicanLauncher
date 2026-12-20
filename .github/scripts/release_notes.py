"""Preserve release notes and refresh only the generated breaking changes section."""

import json
import re
import subprocess
import sys
from pathlib import Path

START = "<!-- anmican:breaking:start -->"
END = "<!-- anmican:breaking:end -->"


def run(*args):
    return subprocess.check_output(args, encoding="utf-8")


def previous_tag(tag):
    # Stable users may have skipped every prerelease.
    filters = [] if "-" in tag else ["--exclude", "v*-*"]
    if not run("git", "rev-list", "--parents", "-n1", "HEAD").split()[1:]:
        return None
    base = run("git", "describe", "--tags", "--abbrev=0", "--always",
               "--match", "v[0-9]*", *filters, "HEAD^").strip()
    return base if base.startswith("v") else None


def breaking_changes(base):
    revision = f"{base}..HEAD" if base else "HEAD"
    log = run("git", "log", "--reverse", "-z", "--format=%h%x00%s%x00%b", revision)
    fields = iter(log.removesuffix("\0").split("\0")) if log else iter(())
    changes = []
    for sha, title, body in zip(fields, fields, fields, strict=True):
        if not re.match(r"^[\w-]+(?:\([^)]+\))?!:", title):
            continue
        sections = re.split(r"(?im)^BREAKING[ -]CHANGE:[ \t]*", body)[1:]
        if not sections:
            sys.exit(f"{sha} is marked ! but has no BREAKING CHANGE: footer")
        for section in sections:
            text = re.split(r"(?m)^[\w-]+: |^\w+ #\d+", section, maxsplit=1)[0].strip()
            if not text:
                sys.exit(f"{sha} has an empty BREAKING CHANGE: footer")
            if text not in changes:
                changes.append(text)
    return changes


def release_body(tag, base):
    # The list endpoint also includes unpublished drafts for the workflow token.
    pages = json.loads(run("gh", "api", "--paginate", "--slurp",
                           "repos/{owner}/{repo}/releases?per_page=100"))
    for page in pages:
        for release in page:
            if release["tag_name"] == tag and release.get("body"):
                return release["body"]
    args = ["-f", f"previous_tag_name={base}"] if base else []
    return run("gh", "api", "repos/{owner}/{repo}/releases/generate-notes",
               "-f", f"tag_name={tag}", *args, "--jq", ".body")


def compose(body, changes):
    if not changes:
        return body
    items = "\n".join("- " + text.replace("\n", "\n  ") for text in changes)
    block = f"{START}\n## Breaking changes / 破坏性变更\n\n{items}\n{END}"
    if START in body and END in body:
        return re.sub(f"{START}.*?{END}", lambda _: block, body, count=1, flags=re.S)
    return f"{block}\n\n{body}"


if __name__ == "__main__":
    tag, output = sys.argv[1:]
    base = previous_tag(tag)
    changes = breaking_changes(base)
    print(f"Found {len(changes)} breaking changes since {base or 'the first commit'}")
    Path(output).write_text(compose(release_body(tag, base), changes), encoding="utf-8")
