# The console

What is under `screen.inc` and `kit.inc`. A frame is 1/60 second and 29,780 cycles. The picture is 256 by 240 pixels.
Many televisions, and some emulators, cut off the first and last eight lines, so put nothing that matters there.

## The background

- 32 by 30 tiles of 8 by 8. The tile at `row`,`column` is at `$2000 + 32*row + column`.
- To write there: high byte of the address to `PPUADDR`, low byte to `PPUADDR`, then tile after tile to `PPUDATA`. The
  address goes up by one each time, or by 32, down the screen, after `lda #4`, `sta PPUCTRL`.
- Only in `setup`, when the picture is off, or in the 2,270 cycles right after `jsr vblank`. Afterwards `jsr shown`: writing to
  `PPUADDR` moves the picture, and that puts it back. With the kit use `put` and forget all this.
- `screen.inc` has already filled the screen with blanks and colour set 0.

| Row | 0 | 2 | 4 | 8 | 12 | 13 | 16 | 20 | 24 | 26 | 28 |
|---|---|---|---|---|---|---|---|---|---|---|---|
| Address | `$2000` | `$2040` | `$2080` | `$2100` | `$2180` | `$21A0` | `$2200` | `$2280` | `$2300` | `$2340` | `$2380` |

## Its colours

- 64 bytes from `$23C0`, eight to a row. Each is for 32 by 32 pixels, that is 4 by 4 tiles: bits 0-1 for the upper left 2 by 2, 2-3 upper
  right, 4-5 lower left, 6-7 lower right. The value is one of the four sets.
- The byte for `row`,`column` is at `$23C0 + 8*(row/4) + column/4`.
- The same set everywhere: `$00`, `$55`, `$AA` or `$FF` for sets 0 to 3.

## The palette

`palette:` is 32 bytes: four sets of four for the background, four for the sprites. The first of every set is the same colour for all, the
one behind everything: write it eight times. Colour 0 of a sprite is see-through.

| | Dark | Middle | Light | Pale |
|---|---|---|---|---|
| Grey | `$00` | `$10` | `$20` | `$30` white |
| Blue | `$01` `$02` | `$11` `$12` | `$21` `$22` the sky | `$31` `$32` |
| Purple, pink | `$03` `$04` `$05` | `$13` `$14` `$15` | `$23` `$24` `$25` | `$33` `$34` `$35` |
| Red, orange | `$06` `$07` brown | `$16` `$17` | `$26` `$27` | `$36` skin `$37` |
| Yellow, green | `$08` `$09` `$0A` | `$18` `$19` `$1A` | `$28` `$29` `$2A` | `$38` `$39` `$3A` |
| Turquoise | `$0B` `$0C` | `$1B` `$1C` | `$2B` `$2C` | `$3B` `$3C` |

Black is `$0F`. Do not use `$0D`.

The game's own sets, which its tiles were drawn for (the first byte left out):

| Background | | Sprites | |
|---|---|---|---|
| `$29,$1A,$0F` | green: pipes, bushes, hills | `$16,$27,$18` | Mario |
| `$36,$17,$0F` | brown: ground, bricks | `$30,$27,$19` | Luigi; `$37,$27,$16` for Fire Mario |
| `$30,$21,$0F` | white and blue: clouds, white letters | `$1A,$30,$27` | green koopas |
| `$27,$17,$0F` | gold: coins, question blocks | `$16,$30,$27` | red: mushrooms, red koopas |
| | | `$0F,$36,$17` | goombas |

## Sprites

- 64 of 8 by 8, or 32 figures side by side. Four bytes each: the line above it (so y minus 1), the tile, attributes, x.
- Attributes: bits 0-1 the colour set, `$20` behind the background, `$40` mirrored, `$80` upside down.
- Not more than eight in one line of the picture; the others are not shown. That is four figures next to each other.
- A line of `$EF` or more hides one.
- The kit keeps them at `sprites` (`$0600`). Without it write them to `OAMDATA` after `lda #0`, `sta OAMADDR`, or a page at once: `lda #>page`, `sta OAMDMA`.

## The pads

Without the kit: write 1 and then 0 to `JOY1`, then read `JOY1` eight times. Bit 0 is A, B, Select, Start, Up, Down, Left, Right. `$4017` is the second one.

## What is taken

`screen.inc` clears the zero page, keeps the NMI off and draws tiles for sprites from the first half of the pictures, those of the background from
the second. Leave it that way: the NMI would call the game's own code, because its address is in the ROM.
