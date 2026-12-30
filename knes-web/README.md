# kNES in the browser

The emulator core compiled from its JVM bytecode to JavaScript with [TeaVM](https://teavm.org),
plus a small player around it. There is no server side: ROMs, sound and picture stay in the
visitor's browser, and any static file host will do.

| Page | What |
|---|---|
| `/` | the mario-ace-webmcp site: two recordings, the player with the instruction for Claude beside it, the menu, an editor (folded) and the history |
| `/exploit.html` | the exploit step by step for people who have never heard of it, with something to try at each step |
| `/embed.html` | only the player, filling the frame it is in; **Programs** opens the menu over the screen |

All take `?rom=<URL>` to start with a given cartridge instead of one of ours. A ROM on another
domain needs `Access-Control-Allow-Origin` from its server.

## mario-ace-webmcp

The front page goes from watching to doing. A film of what the exploit can do comes first, then a real
session of Claude, sped up, next to the program it made, and then the player. Opening
*Super Mario Bros.* in it unfolds the instruction for Claude, with the name of the visitor's file in it
(`openInstruction` in `site.js`). Whoever has no ROM gets a game of ours to break by hand.

**Our game** is `src/main/demo/hack.asm`. It asks for a name, has space for 8 letters and does not check,
so the ninth letter changes the number of a greeting, the game jumps to the name, and the name runs as
code. The letter 6 is the instruction that doubles a byte, and the numbers of the game are at the letters
they begin with: `6H6H6H6HA` makes 16 heroes. `hack.js` is the panel beside it. `#name=<LETTERS>` in the
address offers another name.

**The recordings** are in `media/`. `thanks.json` has what Claude wrote and did and when, 15 times
faster. `thanks.mp4` is the finished program at normal speed; it says thank you as the session ends.
`thanks.asm` is the program as Claude left it. `film.mp4` is the exploit, Snake, Pong and Minesweeper. They
show the game's own graphics; there is no part of its ROM in the site.

## The menu


The menu of programs that are typed into *Super Mario Bros.* through its pads, as in the desktop
interface ([what it is](../README.md#mario-ace)). It appears once the game is in the player. The visitor opens an `.nes` file of their own,
picks a program and presses **Run it**. The game starts over, Mario plays to the glitch, the
program goes in and the pads come back. **Stop** gives them back earlier. Fast forward covers the
minute to the glitch in several seconds, without sound. The site shows six programs first, and the
rest behind **Show all programs** (`first` in `site.js`).

**Your own code** is 6502 assembly from the editor on the page, with the same assembler and the
same `.include` files as our programs. **Copy a link** puts what is chosen into the address after
the `#`, the source included (`editor.js`), so it reaches whoever opens the link and no server.
Opening such a link runs nothing by itself.

**From a file** takes an `.r08` tape of somebody else's. It stays in the browser like the ROM.

The programs and the runner are in `knes-ace`, shared with the desktop; `ace.js` only draws the
menu. A program added to `Ace.ALL` appears here by itself. Those by other people come with their
licences, which the site serves from `licenses/`.

## The exploit, explained

`exploit.html` is for readers who know no assembly. Its demonstrations compute their answers, they do
not play back a recording: `bytes.js` reads bytes as 6502 instructions, `toy.js` turns buttons into
bytes, `exploit.js` has the list that overflows, the brick number, the table, the sounds and the score.
`tour.js` is the guided run with the visitor's own cartridge. It stops the console in the frames in
`STOPS` and shows what is in its memory there.

The words on the pages are kept simple on purpose: short sentences, one word for one thing ("controller",
never "pad"), no term without its explanation.

## An agent at the pads

`agent.js` offers the page to AI agents as tools of [WebMCP](https://github.com/webmachinelearning/webmcp):
`read_guide`, `read_source`, `write_code`, `edit_code`, `run_program`, `press`, `look`, `read_memory`,
`show_tiles` and `hand_over`. The console stands still between two calls. The player's own Play button takes the
pads back, and the call that was going on says so. Of the cartridge a tool shows only its tiles, as
a picture on the page.

What an agent has to know is in [`plugins/mario-ace/skills`](../plugins/mario-ace/skills): how to go
about a game, a change to the game or a mistake, and a reference for the assembler, `kit.inc`, the
console, the tiles, the game's memory, its sound and all the limits. The build puts it into `guide/`,
where `read_guide` gets it by topic. `knes.test.mjs` checks the programs and the names in it; keep the
rest true when the assembler or the include files change.

`kit.inc` has what most games need (pads, sprites, tiles, numbers, chance, collisions), and
`catch.asm` is a whole small game to start from. Both are in the editor for people as well.

With Claude Code, once:

```bash
claude mcp add mario-ace -- npx -y chrome-devtools-mcp@latest --isolated \
  --categoryExperimentalWebmcp --chromeArg=--enable-features=WebMCP --no-usage-statistics
```

Then ask it to open the page, `http://localhost:8080` included, and to list the WebMCP tools. It can put
your ROM into the player by itself if you start it in the folder that has the file; otherwise open it
in the window it uses.

The same server and the skills are also a plugin for Claude Code, so that a sentence like "make a game
for the Mario page" is enough:

```bash
claude --plugin-dir plugins/mario-ace                               # from a copy of this repository
claude plugin install mario-ace --marketplace ArturSkowronski/kNES  # or from GitHub
```

Use either the plugin or the command above, not both.

WebMCP is an experiment. In December 2026 Chrome has it behind a flag, which the command above
sets, or for sites with an origin trial token. The API is `document.modelContext` there and
`window.toolManager` in the draft; the page tries the second first.

## The look

`brand.css` has the colours, the letters and the buttons that both pages use. The mark
(`brand/icon.svg`) is ours, and there is nothing of Nintendo's in it. The Visdom logo is the official
file, not to be redrawn or recoloured. Jersey 10 (names and headings) and Geist (the rest) come with the
site, both under the OFL.

`brand/card.png` is the picture for link previews, 1200 by 630. To make it again, copy
`src/main/brand/card.html` into the built site, open it from a local server in a window of that size
and take a screenshot. The `og:` addresses in `index.html` name `mario-ace-webmcp.fly.dev`; change them if
you host the site elsewhere.

## Embedding

```html
<iframe src="https://YOUR-HOST/embed.html" title="kNES"
  width="512" height="528" style="border: 0; max-width: 100%"
  allow="autoplay; fullscreen; gamepad"></iframe>
```

Any site may do this by default. To allow only some, set `FRAME_ANCESTORS` on the server, for
example to `https://example.com https://*.example.org`.

## Running it here

```bash
./gradlew :knes-web:site                          # writes knes-web/build/site
npx serve knes-web/build/site                     # or any other static server
```

Opening the files straight from disk does not work: browsers load modules only over HTTP.

## Deploying

**Fly.io**, from the root of the repository:

```bash
fly launch --copy-config --name <your-app-name>   # the first time
fly deploy                                        # after that
```

`fly.toml` asks for one 256 MB machine in Frankfurt that stops when nobody is visiting. To
restrict embedding: `fly secrets set FRAME_ANCESTORS="https://example.com"`.

**A host that builds Dockerfiles**: point it at the repository. The `Dockerfile` in the root
needs no arguments, listens on `$PORT` (8080 if unset) and answers health checks on `/health`.

**A static host**: upload `knes-web/build/site`. All addresses are relative, so a subdirectory
works too. The host must not send `X-Frame-Options`, or embedding will be blocked.

Serve it over HTTPS. On a plain HTTP address other than localhost browsers refuse the audio
API it uses, and games play silently.

## Cartridges

`roms/demo.nes` is ours: `src/main/demo/demo.asm`, assembled by `DemoRomTest`. Another file put
into `src/main/webapp/roms` is published with the site and starts with `?rom=roms/<file>`; git
ignores it, but the deployment does not. Publish only what you have the rights to.

## Tests

`WebEmulatorTest` runs the exported functions on the JVM, and `src/test/js/knes.test.mjs` runs
the JavaScript against the same fingerprint of picture and sound. With the game in
`roms/smb.nes` it also runs every program of the menu in it and checks every stop of the guided tour
against the memory of the console; without it those tests are skipped. The table in `bytes.js` is checked
against the CPU of the emulator, and the buttons in `toy.js` against the tape.

```bash
./gradlew :knes-web:test :knes-web:site && node --test knes-web/src/test/js/knes.test.mjs
```
