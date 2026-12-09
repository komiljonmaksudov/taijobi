# taijobi-mcp

Your word list and dictionaries on the Mac, for Claude (or any MCP client).
It runs over stdio and speaks MCP 2026-07-28 only.

It reads the same files as the Android app:

| What | Where | Change with |
|---|---|---|
| Word list | `~/Eigenheim/Apps/taijobi/words/<lang>/<Word>.md` | `TAIJOBI_WORDS` |
| Built-in dictionaries | `~/Library/Application Support/taijobi/dictionaries/*.bin` | `TAIJOBI_DICTS` (`:`-separated) |
| Your own `.bin` dictionaries | `~/Eigenheim/Dictionaries/` | `TAIJOBI_DICTS` |
| The Eigenheim folder | `~/Eigenheim` | `EIGENHEIM` |
| This Mac's device id | `~/Library/Application Support/taijobi/device` | `TAIJOBI_HOME` |

Each saved word is one Markdown note, the same notes the Android app writes
and Obsidian opens. Saving a word again adds the new sentence to its note;
removing a word deletes its note. A note is always rewritten whole (a hidden
temp file, then a rename), so Eigenheim never syncs half of one. Conflict
copies (`Herz (conflict from Poco, 2026-12-10).md`) are merged into the note
and deleted on the next read.

An old JSONL word list (`words/*.jsonl`) is turned into notes on the first
read; once every note is checked, the JSONL files move to `Apps/taijobi/archive/`.

Eigenheim keeps app files in `Apps/<app>/`. A taijobi folder from before
2026-12-09 at `~/Eigenheim/Taijobi` is moved to `Apps/taijobi` at start, in one
rename (so Eigenheim syncs one move and the files keep their dates), unless
`TAIJOBI_WORDS` is set.

## Build and set up

```sh
cd taijobi-mcp && zig build -Doptimize=ReleaseSafe
mkdir -p ~/Library/Application\ Support/taijobi/dictionaries
cd ~/Library/Application\ Support/taijobi/dictionaries
for f in cedict decomp dedict endict trdict; do curl -fO https://taijobi.com/data/$f.bin; done
~/path/to/taijobi-mcp/zig-out/bin/taijobi-mcp --check
```

`--check` prints the device id, the number of words and the dictionaries it found.

Claude Code:

```sh
claude mcp add taijobi -- ~/path/to/taijobi-mcp/zig-out/bin/taijobi-mcp
```

Claude Desktop (`~/Library/Application Support/Claude/claude_desktop_config.json`):

```json
{ "mcpServers": { "taijobi": { "command": "/Users/you/path/to/taijobi-mcp/zig-out/bin/taijobi-mcp" } } }
```

## Tools

- `lookup_word` returns the dictionary entries in all four languages, a German compound split, the parts of each Chinese character, and whether the word is already saved.
- `split_sentence` returns the tokens; Chinese words get pinyin and English.
- `search_words` searches the saved words by the word, the sentence or the source.
- `get_word` returns one saved word with every sentence and source, plus its dictionary entry.
- `add_word` saves a word with its sentence and source. It takes the language from the dictionary that has the word.
- `remove_word` removes a word.

Pinyin, meanings and splits come from the dictionaries, never from the model.
The server's instructions say so to the client.

## Test

`zig build test` runs the id tests. The id must match the phone's
`"$lang:${word.trim().lowercase()}"`.
