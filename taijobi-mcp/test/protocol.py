"""End-to-end test of taijobi-mcp over stdio, without dictionaries.

    python3 test/protocol.py zig-out/bin/taijobi-mcp

Pins what used to be prose: MCP 2026-07-28 only, initialize refused with
-32022, notifications unanswered, one line per message, and the word notes
in the format the Android app reads (libtaijobi/src/notes.zig).
"""

import json
import os
import subprocess
import sys
import tempfile

exe = os.path.abspath(sys.argv[1])
META = {"io.modelcontextprotocol/protocolVersion": "2026-07-28", "io.modelcontextprotocol/clientCapabilities": {}}
failures = []


def check(cond, what):
    if not cond:
        failures.append(what)


def run(home, words, messages):
    env = dict(os.environ, TAIJOBI_HOME=home, TAIJOBI_WORDS=words, TAIJOBI_DICTS=os.path.join(home, "none"))
    proc = subprocess.run([exe], input="".join(json.dumps(m, ensure_ascii=False) + "\n" for m in messages),
                          capture_output=True, text=True, env=env, timeout=30)
    check(proc.returncode == 0, f"exit code {proc.returncode}: {proc.stderr}")
    lines = proc.stdout.split("\n")
    check(lines[-1] == "", "stdout ends with a newline")
    return {r.get("id"): r for r in map(json.loads, lines[:-1])}


def call(i, name, args):
    return {"jsonrpc": "2.0", "id": i, "method": "tools/call", "params": {"name": name, "arguments": args, "_meta": META}}


def text(r):
    return r["result"]["content"][0]["text"]


HERZ = """---
title: Herz
lang: de
added: 2026-12-01T10:00:00Z
changed: 2026-12-01T10:00:00Z
device: Poco
number: 3
tags: []
found:
  - added: 2026-12-01T10:00:00Z
    sentence: Er hörte sein Herz.
    source: "[[Der Steppenwolf#page=34]]"
    device: Poco
---

# Herz

My own words about Herz.
"""

HERZ_CONFLICT = HERZ.replace("changed: 2026-12-01T10:00:00Z", "changed: 2026-12-02T10:00:00Z").replace("tags: []", "tags: [b1]")


def front(path):
    return open(path).read().split("---\n")[1]


with tempfile.TemporaryDirectory() as tmp:
    home, words = os.path.join(tmp, "home"), os.path.join(tmp, "Apps", "taijobi", "words")
    os.makedirs(os.path.join(words, "de"))
    # Another device's note, its conflict copy, and a temp file to ignore.
    with open(os.path.join(words, "de", "Herz.md"), "w") as f:
        f.write(HERZ)
    with open(os.path.join(words, "de", "Herz (conflict from Poco, 2026-12-02).md"), "w") as f:
        f.write(HERZ_CONFLICT)
    with open(os.path.join(words, "de", ".Hand.md.tmp"), "w") as f:
        f.write("half a note")

    r = run(home, words, [
        {"jsonrpc": "2.0", "id": 1, "method": "initialize", "params": {"protocolVersion": "2025-11-25"}},
        {"jsonrpc": "2.0", "id": 2, "method": "server/discover", "params": {"_meta": META}},
        {"jsonrpc": "2.0", "id": 3, "method": "tools/list", "params": {"_meta": META}},
        {"jsonrpc": "2.0", "method": "notifications/cancelled", "params": {}},
        {"jsonrpc": "2.0", "id": 4, "method": "tools/list", "params": {}},
        {"jsonrpc": "2.0", "id": 5, "method": "tools/list", "params": {"_meta": dict(META, **{"io.modelcontextprotocol/protocolVersion": "2025-11-25"})}},
        {"jsonrpc": "2.0", "id": 6, "method": "tools/list", "params": {"_meta": {"io.modelcontextprotocol/protocolVersion": "2026-07-28"}}},
        call(7, "search_words", {"query": "steppenwolf"}),
        call(8, "add_word", {"word": "Ärger", "lang": "de", "sentence": "So ein ÄRGER heute.", "source": {"name": "Zeit", "url": "https://zeit.de/x"}}),
        call(9, "add_word", {"word": "Hand"}),
        call(10, "get_word", {"word": "herz"}),
        call(11, "add_word", {"word": "herz", "lang": "de", "sentence": "Herz über Kopf.", "source": {"name": "Notizen", "page": 2}}),
        call(12, "nope", {}),
        {"jsonrpc": "2.0", "id": 13, "method": "resources/list", "params": {"_meta": META}},
        call(14, "add_word", {"word": "Tisch", "lang": "de"}),
        call(15, "remove_word", {"word": "Tisch"}),
    ])

    check(r[1]["error"]["code"] == -32022 and r[1]["error"]["data"]["supported"] == ["2026-07-28"], "initialize is refused, naming 2026-07-28")
    d = r[2]["result"]
    check(d["resultType"] == "complete" and d["supportedVersions"] == ["2026-07-28"] and "tools" in d["capabilities"], "server/discover")
    check(d["_meta"]["io.modelcontextprotocol/serverInfo"]["name"] == "taijobi", "serverInfo in result _meta")
    names = [t["name"] for t in r[3]["result"]["tools"]]
    check(names == ["lookup_word", "split_sentence", "search_words", "get_word", "add_word", "remove_word"], f"tools/list: {names}")
    check(all(t["inputSchema"]["type"] == "object" for t in r[3]["result"]["tools"]), "every inputSchema is an object")
    check(None not in r, "a notification gets no answer")
    check(r[4]["error"]["code"] == -32602, "missing _meta version is -32602")
    check(r[5]["error"]["code"] == -32022, "another version is -32022")
    check(r[6]["error"]["code"] == -32602, "missing clientCapabilities is -32602")
    found = json.loads(text(r[7]))
    check(found["total"] == 1 and found["words"][0]["word"] == "Herz", f"search by source finds the other device's word: {found}")
    added = json.loads(text(r[8]))
    check(added == {"id": "de:ärger", "new": True, "note": "de/Ärger.md", "found_in": 1}, f"add_word: {added}")
    check(r[9]["result"]["isError"], "add_word without a dictionary or lang is an error, not a guess")
    got = json.loads(text(r[10]))["words"][0]
    check(got["sightings"][0]["source"] == "[[Der Steppenwolf#page=34]]", f"get_word keeps the source: {got}")
    check(got["tags"] == ["b1"], f"the conflict copy's newer tags win: {got}")
    again = json.loads(text(r[11]))
    check(again == {"id": "de:herz", "new": False, "note": "de/Herz.md", "found_in": 2}, f"saving again adds a place: {again}")
    check(r[12]["error"]["code"] == -32602, "unknown tool")
    check(r[13]["error"]["code"] == -32601, "unknown method")
    check(json.loads(text(r[15])) == {"removed": "de:tisch", "note": "de/Tisch.md"}, f"remove_word: {text(r[15])}")

    check(sorted(os.listdir(os.path.join(words, "de"))) == [".Hand.md.tmp", "Herz.md", "Ärger.md"], f"files: {os.listdir(os.path.join(words, 'de'))}")
    ae = front(os.path.join(words, "de", "Ärger.md"))
    check("title: Ärger\nlang: de\n" in ae and "device: Mac\n" in ae and "number: 4\n" in ae, f"new note: {ae}")
    check("    sentence: So ein ÄRGER heute.\n    at: [7, 5]\n    source: https://zeit.de/x\n" in ae, f"place, at counts code points: {ae}")
    herz = open(os.path.join(words, "de", "Herz.md")).read()
    check(herz.endswith("# Herz\n\nMy own words about Herz.\n\n> **Herz** über Kopf.\n> — [[Notizen#page=2]] · " + herz[-11:]), f"the user's text is kept, the place appended: {herz}")
    check(herz.count("  - added:") == 2 and "[[Notizen#page=2]]" in herz, f"second place: {herz}")

with tempfile.TemporaryDirectory() as tmp:
    # The old JSONL list becomes notes once, and the JSONL goes to archive/.
    home, words = os.path.join(tmp, "home"), os.path.join(tmp, "Apps", "taijobi", "words")
    os.makedirs(words)
    with open(os.path.join(words, "poco-1234abcd.jsonl"), "w") as f:
        f.write('{"k":"w","id":"de:herz","t":1000,"set":{"word":"Herz","lang":"de"}}\n')
        f.write('{"k":"s","id":"s1","t":1001,"set":{"w":"de:herz","sentence":"Er hörte sein Herz.","src":{"kind":"file","name":"Der Steppenwolf","page":34}}}\n')
        f.write('{"k":"w","id":"zh:了","t":1002,"set":{"word":"了","lang":"zh"}}\n')
        f.write('{"k":"w","id":"de:hal')
    r = run(home, words, [call(1, "search_words", {})])
    listed = json.loads(text(r[1]))
    check(listed["total"] == 2, f"migrated words: {listed}")
    check(sorted(os.listdir(os.path.join(tmp, "Apps", "taijobi", "archive"))) == ["poco-1234abcd.jsonl"], "JSONL moved to archive/")
    check(sorted(os.listdir(words)) == ["de", "zh"], f"words/: {os.listdir(words)}")
    check("lang: zh-Hans\n" in front(os.path.join(words, "zh", "了.md")), "zh becomes zh-Hans")
    check("source: \"[[Der Steppenwolf#page=34]]\"" in open(os.path.join(words, "de", "Herz.md")).read(), "the place survives")

    # A later JSONL file from an old app with the same name: a second archive copy, nothing overwritten.
    with open(os.path.join(words, "poco-1234abcd.jsonl"), "w") as f:
        f.write('{"k":"w","id":"de:tisch","t":2000,"set":{"word":"Tisch","lang":"de"}}\n')
    r = run(home, words, [call(1, "search_words", {})])
    check(json.loads(text(r[1]))["total"] == 3, "the later file's word is added")
    check(sorted(os.listdir(os.path.join(tmp, "Apps", "taijobi", "archive"))) == ["poco-1234abcd 2.jsonl", "poco-1234abcd.jsonl"], f"archive: {os.listdir(os.path.join(tmp, 'Apps', 'taijobi', 'archive'))}")

with tempfile.TemporaryDirectory() as tmp:
    # The folder before 2026-12-09, Eigenheim/Taijobi, moves to Apps/taijobi in one rename.
    eig = os.path.join(tmp, "Eigenheim")
    os.makedirs(os.path.join(eig, "Taijobi", "words", "de"))
    note = os.path.join(eig, "Taijobi", "words", "de", "Herz.md")
    with open(note, "w") as f:
        f.write(HERZ)
    os.utime(note, (1765100000, 1765100000))
    with open(os.path.join(eig, "Taijobi", "README.md"), "w") as f:
        f.write("# Taijobi\n")
    env = dict(os.environ, TAIJOBI_HOME=os.path.join(tmp, "home"), EIGENHEIM=eig, TAIJOBI_DICTS=os.path.join(tmp, "none"))
    env.pop("TAIJOBI_WORDS", None)
    msg = json.dumps(call(1, "search_words", {})) + "\n"
    proc = subprocess.run([exe], input=msg, capture_output=True, text=True, env=env, timeout=30)
    moved = os.path.join(eig, "Apps", "taijobi", "words", "de", "Herz.md")
    check(not os.path.exists(os.path.join(eig, "Taijobi")) and os.path.isfile(moved), f"old folder moved: {os.listdir(eig)}")
    check(int(os.path.getmtime(moved)) == 1765100000, "the move keeps the file's date")
    check(os.path.isfile(os.path.join(eig, "Apps", "taijobi", "README.md")), "README moved along")
    check(json.loads(text(json.loads(proc.stdout.splitlines()[0])))["total"] == 1, "reads the moved notes")
    # Both there (another device moved it, and an old app wrote again): read only Apps/taijobi, touch neither.
    os.makedirs(os.path.join(eig, "Taijobi", "words"))
    subprocess.run([exe], input=msg, capture_output=True, text=True, env=env, timeout=30)
    check(os.path.isdir(os.path.join(eig, "Taijobi", "words")) and os.path.isfile(moved), "both folders left alone")

for f in failures:
    print("FAIL:", f)
print(f"{'FAILED' if failures else 'ok'}: protocol test ({len(failures)} failures)")
sys.exit(1 if failures else 0)
