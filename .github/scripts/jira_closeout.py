"""Fill Jira completion evidence from a green main build."""
import base64
import glob
import json
import os
import re
import urllib.request
import xml.etree.ElementTree as ET

REPO = os.environ["GITHUB_REPOSITORY"]
JIRA_ISSUE_API = "https://amitvsatpathy90.atlassian.net/rest/api/2/issue/"
NOT_AVAILABLE = "N/A"


# ---------- HTTP ----------

def call_api(url, auth, body=None):
    """Send a JSON request; PUT when a body is given."""
    request = urllib.request.Request(
        url,
        data=json.dumps(body).encode() if body else None,
        method="PUT" if body else "GET",
        headers={"Authorization": auth, "Content-Type": "application/json"},
    )
    with urllib.request.urlopen(request, timeout=30) as response:
        raw = response.read()
    return json.loads(raw) if raw else None


def github_get(path):
    """Read a repository resource from the GitHub REST API."""
    url = f"https://api.github.com/repos/{REPO}/{path}"
    return call_api(url, "Bearer " + os.environ["GH_TOKEN"])


def jira_auth():
    """Build the Jira Basic auth header."""
    credentials = f"{os.environ['JIRA_EMAIL']}:{os.environ['JIRA_TOKEN']}"
    return "Basic " + base64.b64encode(credentials.encode()).decode()


# ---------- Formatting ----------

def to_wiki(text):
    """Convert Markdown to Jira markup; None if empty or placeholder."""
    text = re.sub(r"(?m)^[ \t]*[-*] ", "* ", text.strip())
    if not text or "```" in text or re.fullmatch(r"\[[^\]]*\]", text):
        return None
    return re.sub(r"`([^`]+)`", r"{{\1}}", text)


def strip_comments(body):
    """Drop HTML comments left over from the PR template."""
    return re.sub(r"<!--.*?-->", "", body, flags=re.S)


def extract_section(body, title):
    """Return the content of a '## title' section."""
    match = re.search(rf"(?ms)^## {re.escape(title)}[ \t]*$(.*?)(?=^## |\Z)", strip_comments(body))
    return to_wiki(match.group(1)) if match else None


def extract_field(body, label):
    """Return a '- label:' value, including indented sub-bullets."""
    match = re.search(rf"(?m)^- {re.escape(label)}:[ \t]*(.*(?:\n[ \t]+\S.*)*)", strip_comments(body))
    return to_wiki(match.group(1)) if match else None


def file_links(paths, sha):
    """Link each file at the merge commit."""
    base_url = f"https://github.com/{REPO}/blob/{sha}/"
    links = [f"[{path.rsplit('/', 1)[-1]}|{base_url}{path}]" for path in paths]
    return ", ".join(links) or NOT_AVAILABLE


def run_link(run):
    """Link a GitHub Actions run."""
    return f"[GitHub Actions run #{run['run_number']}|{run['html_url']}]"


def summarize_tests():
    """Total the counts across all Surefire reports."""
    reports = glob.glob("surefire/**/TEST-*.xml", recursive=True)
    if not reports:
        raise SystemExit("No surefire reports")

    suites = [ET.parse(report).getroot() for report in reports]
    tests, failures, errors, skipped = (
        sum(int(suite.get(key, 0)) for suite in suites)
        for key in ("tests", "failures", "errors", "skipped")
    )
    return f"{tests} tests run; {failures} failures, {errors} errors, {skipped} skipped."


# ---------- Evidence ----------

def find_merged_pr(sha):
    """Return the PR whose merge commit is this SHA, if any."""
    pulls = github_get(f"commits/{sha}/pulls")
    return next((pr for pr in pulls if pr["merge_commit_sha"] == sha), None)


def build_evidence(run, pr):
    """Map each Jira field label to its value."""
    sha = run["head_sha"]
    pr_checks = github_get(
        f"actions/workflows/ci.yml/runs?head_sha={pr['head']['sha']}"
        "&event=pull_request&status=success"
    )
    changed = [f["filename"] for f in github_get(f"pulls/{pr['number']}/files?per_page=100")]
    body = (pr["body"] or "").replace("\r\n", "\n")

    test_files = [path for path in changed if "src/test/" in path]
    doc_files = [path for path in changed if path.startswith("docs/") or path == "CHANGELOG.md"]

    evidence = {
        "Implementation": extract_section(body, "Change"),
        "Command": extract_field(body, "Commands executed"),
        "Result": summarize_tests(),
        "Post-merge main verification": run_link(run),
        "Regression test": extract_bullets(body, "Regression coverage:"),
        "PR": f"[PR #{pr['number']}|{pr['html_url']}]",
        "Merge commit": f"[{sha}|https://github.com/{REPO}/commit/{sha}]",
        "Merge SHA": sha,
        "Regression test": extract_field(body, "Regression coverage"),
        "ADR / documentation": file_links(doc_files, sha),
    }
    if pr_checks["workflow_runs"]:
        evidence["PR validation"] = run_link(pr_checks["workflow_runs"][0])
    return evidence


# ---------- Jira ----------

def fill_field(description, label, value):
    """Replace a field only if it holds 'TBD.' or a URL."""
    # Supports both 'h2. Label' and '*Label:*' styles.
    heading = rf"(?:h2\. {re.escape(label)}|\*{re.escape(label)}:\*)"
    pattern = rf"(?m)^({heading}\s*)(?:TBD\.|https?://\S+)"  # \s* spans blank lines

    # Lambda keeps backslashes in the value literal.
    updated, count = re.subn(pattern, lambda m: m.group(1) + value, description, count=1)
    if not count:
        print(f"Skipped: {label}")
    return updated


def update_issue(issue_key, evidence):
    """Fill the issue description; write only if changed."""
    auth = jira_auth()
    url = JIRA_ISSUE_API + issue_key
    original = call_api(url + "?fields=description", auth)["fields"]["description"]

    updated = original
    for label, value in evidence.items():
        if value is not None:  # keep TBD so a rerun can fill it
            updated = fill_field(updated, label, value)

    if updated != original:
        call_api(url, auth, {"fields": {"description": updated}})


def main():
    run = github_get(f"actions/runs/{os.environ['RUN_ID']}")
    pr = find_merged_pr(run["head_sha"])
    key = pr and re.search(r"PE2E-\d+", f"{pr['title']} {pr['head']['ref']}")
    if not key:
        print("No PR or Jira key; nothing to do")
        return

    update_issue(key.group(), build_evidence(run, pr))


if __name__ == "__main__":
    main()
