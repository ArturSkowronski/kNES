# Sound

The game's sound engine still works. Write a value once, and it plays it with the next frame; do not write it every frame. With `screen.inc` it is
called by `shown`, with the kit by `nextframe`, in the game by the game.

| Name | Values |
|---|---|
| `SquareFx` `$FF` (in `kit.inc`) | `$01` jump of big Mario, `$02` bump, `$04` stomp, `$08` kick, `$10` pipe or getting hurt, `$20` fireball, `$40` flagpole, `$80` jump of small Mario |
| `Square2Fx` `$FE` | `$01` coin, `$02` a mushroom comes out, `$04` vine, `$08` cannon, `$10` tick of the clock, `$20` power-up, `$40` extra life, `$80` Bowser falls |
| `NoiseFx` `$FD`, no name for it | `$01` bricks break, `$02` flame |
| `AreaMusic` `$FB` | `$01` above ground, `$02` water, `$04` underground, `$08` castle, `$10` clouds, `$40` star. Goes on until something else |
| `EventMusic` `$FC` | `$01` death, `$02` game over, `$04` rescued, `$08` castle done, `$20` level done, `$40` hurry up. Plays once |

- Start the music in `setup`, for example `lda #1`, `sta AreaMusic`.
- After `EventMusic` the area's music does not come back by itself in a game of your own: write it again, or let `jmp start` do it.
- Two effects of the same row in one frame: the later one wins. Different rows play together.
- You cannot hear it. Ask the user whether it sounds right, if it matters.
