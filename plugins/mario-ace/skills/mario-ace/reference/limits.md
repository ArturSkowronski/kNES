# Limits

## Of the space

- 1,536 bytes at `$0200`-`$07FF`. `console.inc` and `screen.inc` take 141 of them, `kit.inc` 354 and its sprites 256, and 144 at the end are not safe.
  Some 640 are yours, or 1,250 without the kit. `write_code` counts what is kept as used, and says how many bytes are `left`.
- The sound engine and `screen.inc` write to places from `$0770` on, so no code or tables there.
- The stack is `$0100`-`$01FF` from the top. In a game of your own `$0100`-`$015F` is free for tables.
- Zero page: yours are `$10`-`$B7` with the kit, `$10`-`$EF` without. `$F0`-`$FF` belong to the sound engine, `$00`-`$0F` are better left alone.
- Inside the game: 90 bytes for `everyframe` with everything in it.

## Of the picture

- No tiles but the game's own. No scrolling with the kit. One screen, 32 by 30 tiles.
- Three colours and the one behind them for each 16 by 16 pixels of the background, four such sets. The same for each sprite.
- Eight sprites, or four figures, in one line of the picture; 64 sprites in all.
- Ten background tiles in a frame with the kit. A whole screen can only be redrawn in `setup`, which `jmp start` runs again.

## Of the console

- No multiplication or division, no numbers past 255 in one byte, no fractions. No `sed` arithmetic: this 6502 ignores it.
- The NMI and the interrupts belong to the game's ROM. Leave them off and wait with `vblank`.
- No clock, no saving, nothing left after a reset, no keyboard: eight buttons on each of two pads.
- Chance is only a sequence: stir it with what the player does.

## Of this page

- Every run starts the game over and takes some seconds. A program cannot be changed while it runs.
- It has only been tried on this emulator, not on a console.
- You can see and read the console, but not hear it.
- Programs of the menu that are not ours (`the-57-second-ending`, `mario-gpt`, `mario-learns`) have no source here.

## Names that are taken

- `console.inc`: `PPUCTRL PPUMASK PPUSTATUS PPUSCROLL PPUADDR PPUDATA OAMDMA JOY1 SoundEngine OperMode AreaMusic EventMusic Square2Fx`
- `screen.inc`: `OAMADDR OAMDATA BLANK start zero wait1 fill attrs colour hide vblank shown`
- `kit.inc`: `queue row column pad fresh frame seed look px py qx qy spot queued sprites SquareFx kitsetup nextframe random sprite figure put number hit`, and all that begin with `k_`
- `game.inc`: `start clear stack move resident wipe forever same`, and its places in memory
