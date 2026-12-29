; Hold A and Mario keeps rising.
WORLD = 0
LEVEL = 0
AREA  = 0
.include "game.inc"

everyframe:
        lda ABbuttons
        bpl down
        lda PlayerYHigh
        beq down                ; above the screen is high enough
        lda #1
        sta PlayerState
        lda #$FD
        sta PlayerYSpeed
down:   rts
.dephase
residentend:

setup:  rts
