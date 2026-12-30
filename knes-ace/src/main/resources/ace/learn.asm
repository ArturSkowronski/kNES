; A Mario who learns World 1-1: smb1-ace-rl by paapa-kusi, see learn.txt.
;
; This part is ours. It takes the place of the original's own loader and start-up code: it
; cleans up, puts the agent's first pieces where they belong and lets the game go on.
;
; The game has a table of four modes and does not check which one it is asked for. With
; OPERMODE as the mode it reads an address out of the code behind that table, and finds the
; agent there, once a frame. Whoever assembles this gives OPERMODE: it is another number in
; another dump of the game.
.include "console.inc"

EndlessLoop = $8057
CtrlMirror  = $0778
MaskMirror  = $0779
QTABLE      = $0140             ; 16 situations, 4 things to do in each
SITUATIONS  = 64

start:  ldx #$FF
        txs
        inx
        stx PPUCTRL
        stx PPUMASK
        txa
clear:  sta $00,x               ; the pages above this one came clean from the loader
        sta $0100,x
        inx
        bne clear

        ldx #piece1end-piece1-1
one:    lda piece1,x
        sta $0101,x
        dex
        bpl one
        ldx #piece2end-piece2-1
two:    lda piece2,x
        sta $013A,x
        dex
        bpl two
        ldx #piece3end-piece3-1
three:  lda piece3,x
        sta $0180,x
        dex
        bpl three

        ldx #SITUATIONS-1
        lda #$80                ; which stands for zero: he knows nothing
table:  sta QTABLE,x
        dex
        bpl table

        lda #1                  ; the luck of the original's recorded run
        sta Random
        lda #$06
        sta MaskMirror
        lda #$F8
        sta $0200               ; sprite 0, below the picture
        lda #OPERMODE
        sta OperMode
        lda #$90
        sta CtrlMirror
        sta PPUCTRL
        jmp EndlessLoop

.include "learn-agent.inc"
