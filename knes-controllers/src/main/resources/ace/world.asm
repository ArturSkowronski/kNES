; A world that is not in the game: whatever follows its tables is read as a level.
; WORLD is given by whoever assembles this. In 36-1 the first digit is the blank tile,
; so the screen says " -1".
LEVEL = 0
AREA  = 0
.include "game.inc"

everyframe:
        rts
.dephase
residentend:

setup:  rts
