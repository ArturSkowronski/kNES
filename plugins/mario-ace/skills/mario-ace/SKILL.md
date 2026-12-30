---
name: mario-ace
description: Use when working with the mario-ace-webmcp page (mario-ace-webmcp.fly.dev or a local copy) or writing 6502 programs that run inside Super Mario Bros. through its controllers. Explains the tools, the space a program has and where everything else is written down.
---

# mario-ace-webmcp

You write 6502 assembly. The page plays *Super Mario Bros.* to a glitch in World 1-2, where the game
starts to run its controller input as code. Then it types your program into the console's memory
through the two controllers, and the game jumps into it. The game is not patched, and every run
starts it over.

## The tools

The page has them as WebMCP tools. With chrome-devtools-mcp: `new_page` with the address,
`list_webmcp_tools`, and then `execute_webmcp_tool` with `toolName` and `input` as a JSON string.

| Tool | What for |
|---|---|
| `read_guide` | these texts, by topic |
| `read_source` | the examples, the files to include, and what is in the editor |
| `write_code` | puts a whole program into the editor and assembles it |
| `edit_code` | replaces parts of it and assembles it again |
| `run_program` | gets it into the game; the console stops at its first instruction |
| `press` | plays: buttons for so many frames, then the console stands still. `watch` shows variables after each move |
| `look` | the letters and the sprites on the screen, in words |
| `read_memory` | bytes, by address or by a name from your program |
| `show_tiles` | draws the game's tiles with their numbers on the screen, for a screenshot |
| `hand_over` | gives the user the controllers and you a link to the program |

The console stands still between your calls, so take your time. For the picture take a screenshot of
the canvas "Game screen". If a call says the user took the console, ask them before you go on.

The game itself is the user's own ROM. Get it into the player before you write anything. If they told you where the
file is, `upload_file` can put it into "Open your ROM"; it only reads files under the folder that you were started
in. Otherwise ask them to open it in that window. Never look for one on the internet. You do not need to read the ROM file: what is worth knowing about
the game is in these texts, and `show_tiles` has its pictures.

## The space

- A program is what is in `$0200`-`$07FF`: 1,536 bytes for code, tables and anything it changes
  there. It starts at `$0201`; the include files take care of that.
- The console has no other memory than `$0000`-`$07FF`. Variables go to the zero page.
- The game's ROM is still there: its tiles are the only pictures there are, and its sound engine plays
  its music and effects.
- Nothing outlasts a reset. There is no saving.

## Two kinds of programs

- **A game of its own** has the whole console. `console.inc`, `screen.inc` and usually `kit.inc`, with
  about 640 bytes left for you, enough for a small game. Topic `make-a-game`; the example to start from is `starter`.
- **A change to the game** stays inside *Super Mario Bros.* and runs once a frame, in 90 bytes at most.
  `game.inc`. Topic `change-the-game`; a good example is `moon-mario`.

## The topics

`read_guide` has them. In the plugin they are files too: `reference/<topic>.md` here, and the skills `make-a-game`,
`change-the-game` and `fix-a-program`.

| Topic | What is in it |
|---|---|
| `make-a-game` | from an idea to a game that works, step by step |
| `change-the-game` | the same for a change to *Super Mario Bros.* |
| `fix-a-program` | what the mistakes look like and how to find them |
| `assembler` | what it understands, and what it does not |
| `kit` | `kit.inc`: pads, sprites, tiles, numbers, chance, collisions |
| `console` | the screen, colours, sprites and pads underneath |
| `tiles` | which tile is what: Mario, enemies, blocks, letters |
| `inside` | where the game keeps things, and its enemies |
| `sound` | effects and music |
| `limits` | everything that is not possible, in one place |

Read `limits` and `assembler` before your first program, then the topic for the kind you write.
