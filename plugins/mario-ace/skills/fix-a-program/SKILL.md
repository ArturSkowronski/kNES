---
name: fix-a-program
description: Use when a program for the mario-ace-webmcp page does not assemble, crashes, shows garbage or does not do what it should.
---

# Fix a program

The tools, and how to reach them, are in the skill `mario-ace`, which is the topic `start`.

Change one thing at a time, and find out before you guess: `watch`, `read_memory` with a name, a screenshot.

## It does not assemble

The message has the line. `game.inc:12` is a line of that file: then what it needs from you is missing.

| It says | It means |
|---|---|
| unknown name | a typing mistake, or a label that an include file wants: `setup`, `main`, `palette`, `figures`, `everyframe`, `residentend` |
| defined twice | the name is taken, perhaps by an include file: the topic `limits` has them all |
| runs into the memory that kit.inc keeps | the code has grown into `$0600`: move the tables behind `.org $0700` |
| runs into the memory that screen.inc keeps | past `$076F`: the program is too long, make it smaller |
| overlaps what is already there | two parts at the same address: look at the `.org` lines |
| outside the program's memory | past `$07FF`, or a missing `.dephase` |
| too far for a branch | turn the condition round and `jmp`, or move the routine |
| no such form | the 6502 does not have that one: `stx $0300,y`, `inc $10,y`, `lda ($10),x` |
| does not fit in a byte | an address in `.byte`: take `<name`, `>name` or `.word` |
| not a number | a sum the assembler cannot do, or two things where one belongs |
| nothing at $0201 | `console.inc` or `game.inc` is missing |

## It crashes

`crashedAt` says where, as a label and a distance.

- A place far from your code: a `jsr` without `rts`, more `pha` than `pla`, or a table that was run as code.
- In your code: something was written over it. Look for `sta table,x` with an x that is too big.
- Inside the game, after a while or after a death: `everyframe` has more than 90 bytes.

## It runs, and looks wrong

| You see | Look at |
|---|---|
| a black or frozen screen | `main` never gets to `nextframe`: a loop that does not end. Look at `crashedAt` and `at` |
| garbage tiles, or the picture jumps | writing to `PPUDATA` outside of `setup`: use `put` |
| tiles missing | more than ten `put` in a frame |
| a sprite in the wrong colours | attributes: the two low bits choose one of the four sprite colour sets |
| the background in the wrong colours | the attribute table: one value for 16 by 16 pixels, see `console` |
| half a figure, or flicker | more than eight sprites in a line; a figure takes two of them |
| a figure that comes out at the other side | its place went past 255: check the edge before you add |
| something moves too fast or never | a button counted every frame: use `fresh`, not `pad` |
| a number that is wrong after 99 or 255 | a byte ends at 255; count in digits, see `kit` |
| all goes well until the second game | `jmp start` clears the zero page only. Tables of yours elsewhere keep what they had |

## Mistakes everybody makes on a 6502

- `adc` without `clc`, `sbc` without `sec`. After `cmp`, carry is set when A is the same or larger.
- `bmi` and `bpl` look at bit 7. To compare numbers from 0 to 255 use `bcc` (less) and `bcs` (not less).
- `lda #10` is the number, `lda 10` is what is at that address.
- X and Y do not survive a call, unless `kit` says so.
- `inc` and `dec` do not change carry, and there is no `inc a`: `clc`, `adc #1`.
