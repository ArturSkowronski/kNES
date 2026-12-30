# Tiles

The pictures are those in the game's ROM, 256 for sprites and 256 for the background. You cannot add any. `show_tiles` draws them all with
their numbers; take a screenshot of the canvas when you want something that is not here, or to see how it looks.

## Letters (background)

`0`-`9` are `$00`-`$09`, `A`-`Z` are `$0A`-`$23`, a blank is `$24`, `-` is `$28`, a small × `$29`, `!` `$2B`, `.` `$AF`. `.text` does it for you.
The letters use colour 1 of their set. Sprites have no letters, only `$F6`-`$FB`, halves of the numbers for points.

## Background, 16 by 16

Upper left, upper right / lower left, lower right.

| What | Tiles | Set in the game |
|---|---|---|
| Ground | `B4 B6` / `B5 B7` | brown |
| Stair block | `AB AD` / `AC AE` | brown |
| Bricks | `45 45` / `47 47`; without the light edge `47 47` / `47 47` | brown |
| Question block | `53 54` / `55 56` | gold |
| Used block | `57 59` / `58 5A` | gold |
| Coin | `A5 A6` / `A7 A8` | gold |
| Pipe, its top, 32 wide | `60 61 62 63` / `64 65 66 67` | green |
| Pipe, below that | `68 69 26 6A`, the same in every row | green |
| Cloud or bush, 32 wide | `24 36 37 24` / `35 25 25 38`, and for a cloud below `39 3A 3B 3C` | white or green |
| Filled with colour 1, 2, 3 | `25`, `26`, `27` | any |

`25`-`27` are good for walls, bars and floors in any colour you like.

## Sprites, 16 by 16

Upper left, upper right / lower left, lower right. A `'` means mirrored: add `$40` to the attributes. All of them look to the right; `look` turns them.

| What | Tiles | Set in `starter` |
|---|---|---|
| Small Mario stands | `3A 37` / `4F 4F'` | 0 |
| Small Mario walks | `32 33` / `34 35`, `36 37` / `38 39`, `3A 37` / `3B 3C` | 0 |
| turns round | `3D 3E` / `3F 40` | 0 |
| jumps | `32 41` / `42 43` | 0 |
| swims | `32 33` / `44 45`, `44 47`, `48 49` | 0 |
| dies | `9E 9E'` / `9F 9F'` | 0 |
| Goomba | `70 71` / `72 73`; walks by mirroring it: `71' 70'` / `73' 72'` | 3 |
| Flat goomba, 16 by 8 | `EF EF'` | 3 |
| Shell | `6E 6E'` / `6F 6F'` | 1 or 2 |
| Mushroom | `76 77` / `78 79` | 2, or 1 for a life |
| Fire flower | `D6 D6'` / `D9 D9'` | 1 |
| Star | `8D 8D'` / `E4 E4'` | 2 |
| Spiny | `96 97` / `98 99`, `9A 9B` / `9C 9D` | 2 |
| Cheep-cheep | `B2 B3` / `B4 B5`, `B6 B3` / `B7 B5` | 2 |
| Buzzy beetle | `AA AB` / `AC AD`, `AE AF` / `B0 B1` | 3 |
| Bullet | `E8 E7` / `EA E9` | 3 |
| Podoboo | `D0 D0'` / `D7 D7'` | 2 |

Taller ones, 16 by 24, from the top (a `figure`, and two times `sprite` above it or below): a koopa walks `-- A5` / `A6 A7` / `A8 A9` and `-- A0` / `A1 A2` / `A3 A4`; a blooper is `DC DC'` / `DF DF'` or
`DC DC'` / `DD DD'` / `DE DE'`; a hammer bro `7D 7C` / `D1 8C` / `D3 D2`; Lakitu `B9 B8` / `BB BA` / `BC BC'`; the Princess `7A 7B` / `DA DB` / `D8 D8'`; a Toad `CD CD'` / `CE CE'` / `CF CF'`; a piranha plant `E5 E5'` / `E6 E6'` / `EB EB'`.
Big Mario is 16 by 32, stands with `00 01` / `4C 4D` / `4A 4A'` / `4B 4B'` and walks with `00`-`07`, `08`-`0F` and `10`-`17`, two to a row.

Some small ones, 8 by 8: `75` a ball, `74` a bubble, `64` and `65` a fireball, `84` a piece of brick, `FC` nothing.

An animation: `lda frame`, `and #8`, `beq` to one figure or the other.
