# Inside Super Mario Bros.

For programs with `game.inc`. These are places in memory; the names in brackets are in `game.inc`, for the rest make your own.

## Mario

| Address | What |
|---|---|
| `$0A` (`ABbuttons`) | A is bit 7, B bit 6, while held |
| `$0B`, `$0C` | up and down; left and right |
| `$1D` (`PlayerState`) | 0 on the ground, 1 jumping, 2 falling, 3 climbing |
| `$33` | looks 1 right, 2 left |
| `$57` | speed sideways, signed: walking up to `$18`, running up to `$28` |
| `$6D`, `$86` | where he is in the level: page and pixel, 256 pixels a page |
| `$9F` (`PlayerYSpeed`) | speed downwards, signed: `$FC` is a jump, `$FF` a slow rise |
| `$B5` (`PlayerYHigh`) | 1 on the screen, 0 above it, 2 below |
| `$CE` (`PlayerY`) | how far down, `$B0` on the ground when small |
| `$0704` (`SwimmingFlag`) | not 0: he swims |
| `$0754` (`PlayerSize`) | 0 big, 1 small |
| `$0756` (`PlayerStatus`) | 0 small, 1 big, 2 fire. Set it together with `PlayerSize` |
| `$079E`, `$079F` | how long nothing can hurt him; how long he has the star. Write `$23` every frame to keep it |

## Enemies

Five of them, 0 to 4, each table has a byte for each; a sixth place is for mushrooms and the like.

| Address | What |
|---|---|
| `$0F`+ (`EnemyFlag`) | 0: there is none. Write 0 and it is gone |
| `$16`+ (`EnemyId`) | which one, see below |
| `$1E`+ | how it is: 0 as usual, bit 5 beaten |
| `$58`+ | speed sideways, signed |
| `$6E`+, `$87`+ | where: page and pixel |
| `$A0`+ | speed downwards |
| `$CF`+ | how far down |

`$00` green koopa, `$02` buzzy beetle, `$03` red koopa, `$05` hammer bro, `$06` goomba, `$07` blooper, `$08` bullet, `$0A` and `$0B` cheep-cheeps, `$0D` piranha plant,
`$0E` jumping koopa, `$11` Lakitu, `$12` spiny, `$2D` Bowser, `$2E` mushroom, flower or star. Those that
the level did not plan for may look or move strangely, because their pictures and places are set up when they appear.
`enemies.inc` turns all that come into `WHO`; look at `hammer-time`.

## The rest

| Address | What |
|---|---|
| `$09` (`FrameCounter`) | goes up every frame |
| `$071A`, `$071C` | the left edge of the picture in the level: page and pixel |
| `$0747` | not 0: everything stands still for that long |
| `$075A` (`Lives`) | how many more |
| `$075E` | coins. The screen has a copy of its own, which changes when he takes one |
| `$075F`, `$075C`, `$0760` (`WorldNumber`, `LevelNumber`, `AreaNumber`) | from zero |
| `$0770` | 0 title, 1 playing, 2 rescued, 3 game over |
| `$07F8`-`$07FA` | the digits of TIME |
| `$FB`, `$FC`, `$FE`, `$FF` | sound, see that topic |

A useful trick: do something only while playing, `lda $0770`, `cmp #1`, `bne out`, and only every few frames, `lda FrameCounter`, `and #7`, `bne out`.

The page before yours, `$0100`-`$015F`, is cleared with every level. Between the game's own places there are few free ones; for a
variable that lasts use a `.byte` inside `everyframe`.
