"""End-to-end test of taijobi-mcp over stdio, without dictionaries.

    python3 test/protocol.py zig-out/bin/taijobi-mcp

Pins what used to be prose: MCP 2026-07-28 only, initialize refused with
-32022, notifications unanswered, one line per message, and the word list
lines in the format the Android app reads (.claude/rules/android.md).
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


with tempfile.TemporaryDirectory() as tmp:
    home, words = os.path.join(tmp, "home"), os.path.join(tmp, "words")
    os.makedirs(words)
    # Another device's file, with a torn last line that must be skipped.
    with open(os.path.join(words, "poco-1234abcd.jsonl"), "w") as f:
        f.write('{"k":"w","id":"de:herz","t":1000,"set":{"word":"Herz","lang":"de"}}\n')
        f.write('{"k":"s","id":"s1","t":1001,"set":{"w":"de:herz","sentence":"Er hörte sein Herz.","src":{"kind":"file","name":"Der Steppenwolf","page":34}}}\n')
        # A device whose clock runs far ahead: our t must still come after it.
        f.write('{"k":"w","id":"de:tisch","t":4102444800000,"set":{"word":"Tisch","lang":"de"}}\n')
        f.write('{"k":"w","id":"de:hal')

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
        call(11, "remove_word", {"word": "Herz"}),
        call(12, "nope", {}),
        {"jsonrpc": "2.0", "id": 13, "method": "resources/list", "params": {"_meta": META}},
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
    check(found["total"] == 1 and found["words"][0]["word"] == "Herz", "search by source finds the other device's word")
    added = json.loads(text(r[8]))
    check(added == {"id": "de:ärger", "new": True, "found_in": 1}, f"add_word: {added}")
    check(r[9]["result"]["isError"], "add_word without a dictionary or lang is an error, not a guess")
    got = json.loads(text(r[10]))["words"][0]
    check(got["sightings"][0]["source"]["page"] == 34, "get_word keeps the source")
    check(json.loads(text(r[11])) == {"removed": "de:herz"}, "remove_word")
    check(r[12]["error"]["code"] == -32602, "unknown tool")
    check(r[13]["error"]["code"] == -32601, "unknown method")

    own = [f for f in os.listdir(words) if f.startswith("mac-")]
    check(len(own) == 1, f"writes exactly one own file: {os.listdir(words)}")
    lines = [json.loads(l) for l in open(os.path.join(words, own[0]))]
    check([l["k"] for l in lines] == ["w", "s", "w"], f"line kinds: {lines}")
    w, s, rm = lines
    check(w["set"] == {"word": "Ärger", "lang": "de", "deleted": False}, f"word line: {w}")
    check(s["set"]["w"] == "de:ärger" and s["set"]["at"] == [7, 5], f"sighting at counts code points: {s}")
    check(s["set"]["src"] == {"kind": "web", "name": "Zeit", "url": "https://zeit.de/x"}, f"source: {s}")
    check(rm == {"k": "w", "id": "de:herz", "t": rm["t"], "set": {"deleted": True}}, f"remove line: {rm}")
    check(w["t"] < s["t"] < rm["t"], "t only grows")
    check(w["t"] > 4102444800000, f"t is past the highest t in any file: {w['t']}")
    other = open(os.path.join(words, "poco-1234abcd.jsonl")).read()
    check(other.endswith('"de:hal'), "never touches another device's file")

    # The same device id on the next start.
    run(home, words, [call(1, "add_word", {"word": "Tisch", "lang": "de"})])
    check(len([f for f in os.listdir(words) if f.startswith("mac-")]) == 1, "device id is kept between starts")

for f in failures:
    print("FAIL:", f)
print(f"{'FAILED' if failures else 'ok'}: protocol test ({len(failures)} failures)")
sys.exit(1 if failures else 0)
