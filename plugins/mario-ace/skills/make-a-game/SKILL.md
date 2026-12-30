---
name: make-a-game
description: Use when asked to make a new small game (or another program with a screen of its own) for the mario-ace-webmcp page, such as a catch, dodge, maze, shooter, puzzle or paddle game in 6502 assembly.
---

# Make a game

The tools, and how to reach them, are in the skill `mario-ace`, which is the topic `start`.

Needs the topics `limits`, `assembler`, `kit` and `tiles` from `read_guide`; `console` and `sound` when you get there.

## 1. Cut the idea down

About 640 bytes are yours after the kit, colours and figures included. `write_code` says how many are `left`. That is one screen, one rule and one thing that gets
harder. Say in one sentence what the player does, how they score and how it ends. Works well:
catching, dodging, a snake, paddles, shooting at a few things, a maze, opening squares, one button and good
timing. Does not fit: scrolling worlds, levels as data, many enemies with minds of their own, stories.

If the user asked for something bigger, build the smallest version that is still fun, and tell them what you left out.

## 2. Start from what works

`read_source` `starter`. It is a whole game: a title line, a floor, a player, a falling thing, a score, lives, getting
faster, the end and starting again. Get the user's ROM into the player and run it once as it is, so that you know your tools work. Then
change it into yours; do not begin with an empty file.

The order in the file: the three includes, constants, variables from `$10`, `setup`, `main`, your
routines, then tables with `figures`, texts and `palette`.

## 3. Plan the memory

- Variables: `$10`-`$B7`, a byte each. A board fits there too, up to about 160 squares.
- Tables that change and do not fit there: `$0100`-`$015F`, the end of the stack's page that nobody reaches. Clear them yourself.
- `$0600`-`$06FF` belongs to the kit. Code cannot run across it. When the code gets past `$05FF`, the
  assembler says so: put `.org $0700` in front of the tables at the end. There is room for 112 bytes, up to `$076F`.

- When it does not fit: one routine for things done twice, a loop over a table instead of copies, fewer kinds of
  things, shorter texts. Leave the walking animation for last.

## 4. The loop

```
main:   jsr nextframe           ; shows the last frame, reads the pads
        ; move things: pad, fresh
        ; decide things: hit, random
        ; draw all sprites again: figure, sprite
        ; at most ten background tiles: put, number
        jmp main
```

Everything after `nextframe` has about 25,000 cycles, some 7,000 instructions. That is plenty: do not optimise for speed, only for size.

## 5. One step at a time

After each, `write_code` or `edit_code`, `run_program` with `your-own-code`, `press` some frames and take a screenshot:

1. The screen: background, floor, colours.
2. The player moves and stops at the edges.
3. The other things move.
4. They meet: `hit`, score, sound.
5. The end, and Start for a new game: `jmp start` begins everything again.
6. It gets harder.

Use `press` with `watch` for the variables: `{"moves":[{"buttons":["Right"],"frames":30}],"watch":["mario","score","lives"]}`.

## 6. Play it properly

Before you hand it over, all of this must be true, seen and not assumed:

- [ ] Both edges of the screen, with the button held for 200 frames.
- [ ] Scoring works, and the score is right after more than nine points.
- [ ] You can lose, the end looks like the end, and Start gives a fresh game: score, lives, places.
- [ ] Nothing on the ground, the title line or the edges is broken after 1,800 frames.
- [ ] It can be won or gets hard, and it is not hard from the first second.
- [ ] A screenshot looks right: Mario has his colours, nothing flickers or hangs in a corner.

Play by what you see: `watch` where things are, then press towards them, in moves of 5 to 20 frames.

## 7. Hand it over

`hand_over`. Give the user the link, the buttons, what to do, and what you left out.
