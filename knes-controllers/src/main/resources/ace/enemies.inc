; World 1-1, but whoever turns up is WHO.
WORLD = 0
LEVEL = 0
AREA  = 0
.include "game.inc"

everyframe:
        lda #WHO
        ldy EnemyFlag
        beq e1
        sta EnemyId
e1:     ldy EnemyFlag+1
        beq e2
        sta EnemyId+1
e2:     ldy EnemyFlag+2
        beq e3
        sta EnemyId+2
e3:     ldy EnemyFlag+3
        beq e4
        sta EnemyId+3
e4:     rts
.dephase
residentend:

setup:  rts
