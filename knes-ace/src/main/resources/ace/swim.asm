; World 1-1, and the air is water.
WORLD = 0
LEVEL = 0
AREA  = 0
.include "game.inc"

everyframe:
        lda #1
        sta SwimmingFlag
        rts
.dephase
residentend:

setup:  rts
