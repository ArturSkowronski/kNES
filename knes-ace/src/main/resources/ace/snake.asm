; Snake. Mario is the head, the coins he has collected follow him, mushrooms are food.
; The board is 16 by 12 squares of 16 by 16 pixels, so a square is one byte: row, column.
.include "console.inc"
.include "screen.inc"

frame  = $10
way    = $11                    ; what one step adds to a square
turn   = $12                    ; the way chosen on the pad
head   = $13                    ; square
food   = $14                    ; square
first  = $15                    ; the head's place in the queue
last   = $16                    ; the tail's
timer  = $17
speed  = $18                    ; frames to a step
dead   = $19
seed   = $1A
score  = $1B                    ; three digits
coin   = $1E                    ; a square to draw a coin on, 0 for none
gone   = $1F                    ; a square to clear, 0 for none
pad    = $20
lo     = $21
hi     = $22
square = $23
left   = $24                    ; 0 or $40: which way Mario looks
queue  = $0500
board  = $0600                  ; not zero where he must not go

setup:  ldx #0
        txa
empty:  sta board,x
        inx
        bne empty
        lda #$20
        sta PPUADDR
        lda #$47
        sta PPUADDR
title:  lda words,x
        sta PPUDATA
        inx
        cpx #wordsend-words
        bne title

        lda #$23                ; the board has the coins' colours
        sta PPUADDR
        lda #$C8
        sta PPUADDR
        ldy #56
        lda #$FF
gold:   sta PPUDATA
        dey
        bne gold

        ldx #191
wall:   cpx #16
        bcc solid
        cpx #176
        bcs solid
        txa
        and #15
        beq solid
        cmp #15
        bne open
solid:  stx square
        inc board,x
        ldy #8
        jsr draw
        ldx square
open:   dex
        cpx #$FF
        bne wall

        lda #$55
        sta head
        sta queue
        tax
        inc board,x
        lda #1
        sta way
        sta turn
        lda #14
        sta speed
        sta timer
        lda #$5A
        sta seed
        sta food
        lda #4
        sta AreaMusic
        rts

main:   jsr vblank
        ldx coin
        beq nocoin
        ldy #4
        jsr draw
nocoin: ldx gone
        beq nogone
        ldy #0
        jsr draw
nogone: lda #0
        sta coin
        sta gone
        lda #$20
        sta PPUADDR
        lda #$56
        sta PPUADDR
        ldx #2
digit:  lda score,x
        sta PPUDATA
        dex
        bpl digit

        lda #0
        sta OAMADDR
        ldx head
        ldy #0
        lda left
        beq looks
        ldy #8
looks:  jsr sprite
        ldx food
        ldy #16
        jsr sprite
        jsr shown

        inc frame
        jsr random
        jsr readpad
        lda dead
        beq alive
        lda pad
        and #$10                ; Start plays again
        beq main
        jmp start
alive:  dec timer
        bne main
        lda speed
        sta timer
        jsr step
        jmp main

step:   lda turn
        sta way
        clc
        adc head
        tax
        lda board,x
        beq free
        inc dead
        lda #1
        sta EventMusic
        rts
free:   inc board,x
        lda head
        sta coin
        stx head
        inc first
        ldy first
        txa
        sta queue,y
        cmp food
        beq eat
        ldy last                ; nothing eaten: the tail moves up
        ldx queue,y
        dec board,x
        stx gone
        inc last
        rts
eat:    lda #1
        sta Square2Fx
        ldx #0
carry:  inc score,x
        lda score,x
        cmp #10
        bne faster
        lda #0
        sta score,x
        inx
        cpx #3
        bne carry
faster: lda speed
        cmp #5
        beq plant
        dec speed
plant:  jsr random
        cmp #192
        bcs plant
        tax
        lda board,x
        bne plant
        stx food
        rts

random: lda seed
        asl a
        bcc even
        eor #$1D
even:   sta seed
        rts

readpad: lda #1
        sta JOY1
        lsr a
        sta JOY1
        ldx #8
button: lda JOY1
        lsr a
        rol pad
        dex
        bne button
        ldx #3
try:    lda pad
        and buttons,x
        beq other
        lda ways,x
        clc                     ; he cannot turn on the spot
        adc way
        beq other
        lda ways,x
        sta turn
        ldy looking,x
        bmi other
        sty left
other:  dex
        bpl try
        rts

; Draws square X with the four tiles at metatiles+Y.
draw:   stx lo
        lda #0
        sta hi
        lda lo
        and #$F0
        asl a
        rol hi
        asl a
        rol hi
        sta lo
        txa
        and #15
        asl a
        ora lo
        clc
        adc #$80
        sta lo
        lda hi
        adc #$20
        sta hi
        jsr half
        lda lo
        ora #$20
        sta lo
half:   lda hi
        sta PPUADDR
        lda lo
        sta PPUADDR
        lda metatiles,y
        sta PPUDATA
        iny
        lda metatiles,y
        sta PPUDATA
        iny
        rts

; Shows the 16 by 16 sprite at figures+Y on square X.
sprite: stx square
        ldx #0
corner: lda square
        and #$F0
        clc
        adc rowof,x
        sta OAMDATA
        lda figures,y
        sta OAMDATA
        iny
        lda figures,y
        sta OAMDATA
        iny
        lda square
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
metatiles: .byte BLANK,BLANK,BLANK,BLANK, $A5,$A6,$A7,$A8, $AB,$AD,$AC,$AE
figures:   .byte $3A,0,$37,0,$4F,0,$4F,$40
           .byte $37,$40,$3A,$40,$4F,0,$4F,$40
           .byte $76,2,$77,2,$78,2,$79,2
words:     .text "MARIO SNAKE    "
wordsend:
palette:   .byte $0F,$30,$30,$30, $0F,$36,$17,$0F, $0F,$30,$21,$0F, $0F,$27,$17,$07
           .byte $0F,$16,$27,$18, $0F,$1A,$30,$27, $0F,$16,$30,$27, $0F,$0F,$36,$17
