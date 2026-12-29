; The last room of 8-4 with the game already won.
WORLD = 7
LEVEL = 3
AREA  = 3
PAGE = 18                       ; where in the castle Mario starts
WAIT = 60
ONBRIDGE = $80
.include "game.inc"

everyframe:
        lda wait
        beq done
        lda OperModeTask
        cmp #3                  ; the level is on the screen
        bne done
        lda #ONBRIDGE           ; he would come in under the bridge, in the lava
        sta PlayerY
        dec wait
        bne done
        lda #2
        sta OperMode
        lda #1                  ; after the bridge has collapsed: the walk
        sta OperModeTask
done:   rts
wait:   .byte WAIT
.dephase
residentend:

setup:  lda #PAGE
        sta $075B               ; the halfway page
        rts
