; Minesweeper. Mario walks over the bricks: A opens one, B puts a question mark on it.
; The board is 16 by 12 squares, as in Snake, and the outer ones are a wall.
.include "console.inc"
.include "screen.inc"

MINES  = 20
SAFE   = 120                    ; 14 by 10, without them

frame  = $10
seed   = $11                    ; two
cursor = $13                    ; square
pad    = $14
before = $15                    ; what was held a frame ago
delay  = $16                    ; until a held direction goes on
laid   = $17                    ; the mines are there: only after the first step
closed = $18                    ; safe squares to open
marks  = $19                    ; question marks left
clock  = $1A                    ; three digits, the last one first
tick   = $1D
over   = $1E                    ; where its word is in `words`, 0 while playing
left   = $1F                    ; 0 or $40: which way Mario looks
tail   = $20                    ; of the queue
drawn  = $21                    ; how far it is on the screen
spread = $22                    ; and how far it is looked at
here   = $23
count  = $24
lo     = $25
hi     = $26
dye    = $27                    ; one of the four palettes, four times
tiles  = $28                    ; four
bits   = $2C
fresh  = $2D                    ; buttons that have just gone down
part   = $2E
board  = $30                    ; $80 wall, $40 marked, $20 open, $10 mine, mines around
queue  = $0100                  ; squares that look different now, 128 of them
shade  = $0180                  ; the 48 bytes of colours on the screen

setup:  stx seed                ; not zero is all it takes
        inc seed
        txa
dark:   sta shade,x
        inx
        cpx #48
        bne dark
        tax
square: txa
        cmp #16
        bcc solid
        cmp #176
        bcs solid
        and #15
        beq solid
        cmp #15
        bne brick
solid:  lda #$80
        sta board,x
brick:  jsr draw
        inx
        cpx #192
        bne square
        ldx #0

        lda #$20
        sta PPUADDR
        lda #$42
        sta PPUADDR
title:  lda head,x
        sta PPUDATA
        inx
        cpx #headend-head
        bne title
        lda #$23
        sta PPUADDR
        lda #$88
        sta PPUADDR
help:   lda head,x
        sta PPUDATA
        inx
        cpx #helpend-head
        bne help

        lda #$57
        sta cursor
        lda #SAFE
        sta closed
        lda #MINES
        sta marks
        lda #4
        sta AreaMusic
        rts

main:   jsr vblank
        lda #3                  ; three squares a frame, so that it is seen to spread
        sta count
more:   ldy drawn
        cpy tail
        beq drew
        ldx queue,y
        iny
        tya
        and #$7F
        sta drawn
        jsr draw
        dec count
        bne more
drew:   lda #$20
        sta PPUADDR
        lda #$48
        sta PPUADDR
        lda marks
        ldx #$FF
tens:   inx
        sec
        sbc #10
        bcs tens
        adc #10
        stx PPUDATA
        sta PPUDATA
        lda #$20
        sta PPUADDR
        lda #$5B
        sta PPUADDR
        ldx #2
digit:  lda clock,x
        sta PPUDATA
        dex
        bpl digit
        ldy over
        beq noword
        lda #$20
        sta PPUADDR
        lda #$4D
        sta PPUADDR
        ldx #6
word:   lda words-1,y
        sta PPUDATA
        iny
        dex
        bne word
noword: jsr mario
        jsr shown

        inc frame
        jsr random
        jsr readpad
        jsr flood
        lda over
        beq playing
        lda fresh
        and #$10                ; Start plays again
        beq idle
        jmp start
playing: jsr walk
        lda drawn               ; nothing is opened while the last one still spreads
        cmp tail
        bne ticks
        lda closed
        bne going
        jsr won
        jmp ticks
going:  ldx cursor
        bit fresh
        bpl notopen
        jsr step
        jmp ticks
notopen: bvc ticks
        jsr mark
ticks:  lda laid
        beq idle
        inc tick
        lda tick
        cmp #60
        bne idle
        lda #0
        sta tick
        tax
carry:  inc clock,x
        lda clock,x
        cmp #10
        bne idle
        lda #0
        sta clock,x
        inx
        cpx #3
        bne carry
idle:   jmp main

won:    ldy #1
        lda #$20
        ldx #$40
        bne ends
step:   lda laid
        bne ready
        jsr lay
        ldx cursor
ready:  lda board,x
        and #$60
        bne nothing
        lda board,x
        and #$10
        bne lost
        jmp open
lost:   ldy #7
        lda #1
        ldx #$20
ends:   sta EventMusic
        sty over
        stx here
        ldx #0                  ; shows where they all were
mine:   lda board,x
        and #$10
        beq none
        lda board,x
        ora here
        sta board,x
        jsr push
none:   inx
        cpx #176
        bne mine
        rts

mark:   lda board,x
        and #$20
        bne nothing
        lda board,x
        and #$40
        bne unmark
        lda marks
        beq nothing
        dec marks
        dec marks
unmark: inc marks
        lda board,x
        eor #$40
        sta board,x
        jmp push

; Opens square X, unless it is a wall, marked or open.
open:   lda board,x
        and #$E0
        bne nothing
        lda board,x
        ora #$20
        sta board,x
        dec closed
push:   ldy tail
        txa
        sta queue,y
        iny
        tya
        and #$7F
        sta tail
nothing: rts

; Looks at the squares in the queue, and opens what is around those with no mines around.
flood:  lda #3
        sta count
look:   ldy spread
        cpy tail
        beq nothing
        ldx queue,y
        iny
        tya
        and #$7F
        sta spread
        lda board,x
        cmp #$20
        bne full
        stx here
        ldy #7
beside: jsr neighbour
        sty bits
        jsr open
        ldy bits
        dey
        bpl beside
full:   dec count
        bne look
        rts

neighbour: lda here
        clc
        adc around,y
        tax
        rts

; Lays the mines, none of them next to where Mario stands.
lay:    lda #MINES
        sta laid
again:  jsr random
        cmp #176
        bcs again
        tax
        stx here
        lda board,x
        and #$90
        bne again
        ldy #8
near:   jsr neighbour
        cpx cursor
        beq again
        dey
        bpl near
        ldx here
        lda board,x
        ora #$10
        sta board,x
        ldy #7
warn:   jsr neighbour
        inc board,x
        dey
        bpl warn
        dec laid
        bne again
        inc laid
        rts

random: ldy #8
        lda seed
shift:  asl a
        rol seed+1
        bcc even
        eor #$39
even:   dey
        bne shift
        sta seed
        rts

readpad: lda pad
        sta before
        lda #1
        sta JOY1
        lsr a
        sta JOY1
        ldx #8
button: lda JOY1
        lsr a
        rol pad
        dex
        bne button
        lda before
        eor #$FF
        and pad
        sta fresh
        rts

walk:   lda pad
        and #$0F
        beq stay
        lda fresh
        and #$0F
        beq held
        lda #16
        sta delay
        bne walks
held:   dec delay
        bne stay
        lda #5
        sta delay
walks:  ldy #3
try:    lda pad
        and buttons,y
        beq other
        lda looking,y
        bmi ahead
        sta left
ahead:  lda cursor
        clc
        adc ways,y
        tax
        lda board,x
        bmi other
        stx cursor
other:  dey
        bpl try
stay:   rts

; Draws square X as it is on the board, tiles and colours.
draw:   ldy #0
        lda board,x
        bmi known               ; a wall
        and #$20
        bne opened
        ldy #4
        lda board,x
        and #$40
        beq known
        ldy #8
        bne known
opened: ldy #12
        lda board,x
        and #$10
        bne known
        ldy #16
known:  lda colours,y
        sta dye
        lda #0
        sta part
copy:   lda metatiles,y
        stx here
        ldx part
        sta tiles,x
        ldx here
        iny
        inc part
        lda part
        cmp #4
        bne copy
        cpy #20
        bne place
        lda board,x             ; how many mines are around it
        and #$0F
        beq place
        sta tiles
        tay
        lda colourof-1,y
        sta dye

place:  txa
        and #$F0
        sta lo
        lda #0
        sta hi
        asl lo
        rol hi
        asl lo
        rol hi
        txa
        and #15
        asl a
        ora lo
        clc
        adc #$80
        sta lo
        lda hi
        adc #$20
        sta PPUADDR
        sta hi
        lda lo
        sta PPUADDR
        lda tiles
        sta PPUDATA
        lda tiles+1
        sta PPUDATA
        lda hi
        sta PPUADDR
        lda lo
        ora #$20
        sta PPUADDR
        lda tiles+2
        sta PPUDATA
        lda tiles+3
        sta PPUDATA

        stx here                ; four squares share a byte of colours
        ldy #0
        txa
        and #1
        beq evencol
        iny
evencol: txa
        and #$10
        beq evenrow
        iny
        iny
evenrow: txa
        and #$0E
        lsr a
        sta lo
        txa
        and #$E0
        lsr a
        lsr a
        ora lo
        tax
        lda dye
        eor shade,x
        and masks,y
        eor shade,x
        sta shade,x
        lda #$23
        sta PPUADDR
        txa
        clc
        adc #$C8
        sta PPUADDR
        lda shade,x
        sta PPUDATA
        ldx here
        rts

; Mario is on the brick he stands on, and behind the number of an open square.
mario:  lda #0
        sta OAMADDR
        ldx cursor
        ldy #0
        lda left
        beq ahead2
        ldy #8
ahead2: lda over
        cmp #7
        bne alive
        ldy #16
alive:  lda board,x
        and #$20
        cpy #16
        bne behind
        lda #0
behind: sta bits
        ldx #0
corner: lda cursor
        and #$F0
        clc
        adc rowof,x
        sta OAMDATA
        lda figures,y
        sta OAMDATA
        iny
        lda figures,y
        ora bits
        sta OAMDATA
        iny
        lda cursor
        asl a
        asl a
        asl a
        asl a
        clc
        adc columnof,x
        sta OAMDATA
        inx
        cpx #4
        bne corner
        rts

rowof:     .byte 31,31,39,39
columnof:  .byte 0,8,0,8
buttons:   .byte $08,$04,$02,$01
ways:      .byte $F0,$10,$FF,$01
looking:   .byte $FF,$FF,$40,$00
around:    .byte $EF,$F0,$F1,$FF,$01,$0F,$10,$11,$00
masks:     .byte $03,$0C,$30,$C0
colours:   .byte $55,0,0,0, $55,0,0,0, $FF,0,0,0, $FF,0,0,0, $00
colourof:  .byte $AA,$FF,$55,$00,$AA,$FF,$55,$00
metatiles: .byte $45,$45,$47,$47, $57,$58,$59,$5A, $53,$54,$55,$56, $7B,$7C,$7D,$7E
           .byte BLANK,BLANK,BLANK,BLANK
figures:   .byte $3A,0,$37,0,$4F,0,$4F,$40
           .byte $37,$40,$3A,$40,$4F,0,$4F,$40
           .byte $9E,0,$9E,$40,$9F,0,$9F,$40
head:      .text "MINES               TIME"
headend:   .text "A OPENS  B MARKS"
helpend:
words:     .text "CLEAR!BOOM! "
palette:   .byte $0F,$30,$30,$30, $0F,$26,$1C,$0F, $0F,$21,$21,$0F, $0F,$27,$17,$0F
           .byte $0F,$16,$27,$18, $0F,$1A,$30,$27, $0F,$16,$30,$27, $0F,$0F,$36,$17
