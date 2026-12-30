# kit.inc

For games with a screen of their own. It takes 354 bytes, `$B8`-`$EF` of the zero page and the page at `$0600`.

```
.include "console.inc"
.include "screen.inc"
.include "kit.inc"
```

You have to have: `setup` (begins with `jsr kitsetup`, ends with `rts`), `main`, `palette` with 32 bytes and `figures`, even if there is nothing in it.

| Call | What it does | Changes |
|---|---|---|
| `jsr kitsetup` | once, first in `setup` | A X |
| `jsr nextframe` | waits for the next frame, shows sprites and tiles, plays the sound, reads the pads, forgets the sprites | A X |
| `jsr figure` | 16 by 16 pixels at `px`,`py`. Y is where in `figures` it begins: 0, 8, 16... | A X Y |
| `jsr sprite` | one tile of 8 by 8: A which, X how far right, Y how far down | A Y |
| `jsr put` | background tile A at `row`,`column`; then `column` is one more | A X |
| `jsr number` | A as three digits there | A X Y |
| `jsr random` | A is any number, 0 to 255 | A |
| `jsr hit` | carry is set if the figures at `px`,`py` and `qx`,`qy` touch: less than 13 pixels apart both ways | A |

- **Pads**: `pad` is what is held, `fresh` what has just gone down; the second pad is at `pad+1` and `fresh+1`. A is
  `$80`, B `$40`, Select `$20`, Start `$10`, Up `$08`, Down `$04`, Left `$02`, Right `$01`: `lda pad`, `and #$01`, `beq notright`.
- **figures** has eight bytes for each: tile and attributes of the upper left, upper right, lower left and lower right.
  `look` is added to the attributes of all: `$40` looks the other way, so set it before each figure. 0 is normal.
- **Sprites** are 64 tiles, so 16 figures. Draw them again every frame. What is drawn first is in front.
- **put** shows up to ten tiles in a frame and drops the rest. More than that belongs in `setup`, or in several frames.
- `frame` counts frames, and starts again after 255. `seed` is always the same at the start, but `nextframe` calls `random`, so what
  comes depends on when the player does something.

## Things it does not do

**Scores past 255**: keep the digits apart, the last one first, and `put` them from the back.

```
addone: ldx #0
carry:  inc digits,x
        lda digits,x
        cmp #10
        bne done
        lda #0
        sta digits,x
        inx
        cpx #4
        bne carry
done:   rts
```

**Many of the same**: tables in the zero page and a loop. Keep X yourself, `figure` changes it.

```
        ldx #3
each:   stx which
        lda shotx,x
        sta px
        lda shoty,x
        beq unused              ; 0 means there is none
        sta py
        ldy #8
        jsr figure
unused: ldx which
        dex
        bpl each
```

**A jump**: a speed downwards that grows. `lda vy`, `clc`, `adc #1`, `sta vy`, then add it to the place; stop at the ground.
Begin with about `-10` (`$F6`), and only when Mario stands.

**Random up to a limit**: `jsr random`, `cmp #LIMIT`, `bcs` back to try again. For 2, 4, 8, 16... just `and #7`.

**A board of squares**: a byte for each in the zero page, 16 to a row: `row*16+column`. Going right is 1, down is 16. Put a wall
around it, and you never have to check the edges. Look at `mario-snake` and `mario-minesweeper`.
