---
name: change-the-game
description: Use when asked to change Super Mario Bros. itself on the mario-ace-webmcp page, for example other physics, enemies, powers, levels or rules, while the game keeps running.
---

# Change the game

The tools, and how to reach them, are in the skill `mario-ace`, which is the topic `start`.

Needs the topics `limits`, `assembler` and `inside` from `read_guide`.

The game goes on as always, and your `everyframe` runs once a frame after it, so you change what
it keeps in memory: hold a value where it is, or do something when a button or a place says so.

```
WORLD = 0                       ; counted from zero: this is World 1-1
LEVEL = 0
AREA  = 0
.include "game.inc"

everyframe:                     ; here: always Fire Mario
        lda #2
        sta PlayerStatus
        lda #0
        sta PlayerSize
        rts
.dephase
residentend:

setup:  rts                     ; once, before the level starts
```

- `.dephase` and `residentend:` have to be there, right after the last byte of `everyframe`.
- **`everyframe` and its tables have 90 bytes, the last `rts` included.** It lives under the stack, and a longer one is overwritten sooner or
  later: at 100 the game crashes. `write_code` counts them for you, as `everyframe`.
- `setup` may be longer. It is gone once the level starts, like everything else outside `everyframe`.
- A variable of your own can live between `everyframe` and `.dephase`: `mine: .byte 0`. The rest of the memory is the game's.
- AREA is 0, except in worlds that begin with a walk into a pipe (1-2, 2-2, 4-2, 7-2): there every level after it is one more.

Try it: `run_program`, then `press` 180 frames for the "WORLD 1-1" screen, and play. The TIME starts at 400.
Test a death too: hold Right until something hits Mario. The change must survive it.

Things that work: gravity and speed, always big or star, other enemies, enemies that stop or run, an endless or
short clock, coins for walking, things that happen when a button is pressed, any level as the first one.
Things that do not fit: new enemies with their own pictures, new levels as data, text on the screen in the middle of a level.
If it needs more than 90 bytes, make it smaller or make a game of its own.
