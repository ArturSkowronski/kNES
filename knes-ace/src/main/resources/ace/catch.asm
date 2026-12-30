; Catch, a small but whole game to start your own from. Mushrooms fall and Mario catches them.
; Three misses and it is over; Start plays again.
.include "console.inc"
.include "screen.inc"
.include "kit.inc"

GROUND = 192                    ; how far down Mario stands

mario   = $10                   ; how far right
facing  = $11                   ; 0, or $40 for left
foodx   = $12
foody   = $13
speed   = $14                   ; pixels a frame
score   = $15
lives   = $16
over    = $17

setup:  jsr kitsetup
        lda #$20                ; the picture is still off, so there is time to draw it all
        sta PPUADDR
        lda #$44
        sta PPUADDR
        ldx #0
title:  lda words,x
        sta PPUDATA
        inx
        cpx #wordsend-words
        bne title

        lda #$23                ; the ground
        sta PPUADDR
        lda #$40
        sta PPUADDR
        ldy #0
        jsr stones
        ldy #2
        jsr stones
        lda #$23                ; and its colours
        sta PPUADDR
        lda #$F0
        sta PPUADDR
        ldx #16
        lda #$55
brown:  sta PPUDATA
        dex
        bne brown

        lda #120
        sta mario
        lda #2
        sta speed
        lda #3
        sta lives
        lda #1
        sta AreaMusic
        jsr showscore
        jmp drop

stones: ldx #16
stone:  lda rock,y
        sta PPUDATA
        lda rock+1,y
        sta PPUDATA
        dex
        bne stone
        rts

main:   jsr nextframe
        lda over
        beq playing
        lda fresh
        and #$10
        bne again
        jmp draw
again:  jmp start               ; from the very beginning

playing: lda pad
        and #$02
        beq notleft
        lda mario
        cmp #8
        bcc notleft
        sbc #3
        sta mario
        lda #$40
        sta facing
notleft: lda pad
        and #$01
        beq notright
        lda mario
        cmp #232
        bcs notright
        adc #3
        sta mario
        lda #0
        sta facing
notright: lda foody
        clc
        adc speed
        sta foody

        lda mario
        sta px
        lda #GROUND
        sta py
        lda foodx
        sta qx
        lda foody
        sta qy
        jsr hit
        bcc notcaught
        inc score
        lda #1
        sta Square2Fx
        jsr showscore
        lda score               ; faster with every eighth, up to six pixels
        and #7
        bne same
        lda speed
        cmp #6
        beq same
        inc speed
same:   jsr drop
        jmp draw

notcaught: lda foody
        cmp #GROUND+4
        bcc draw
        lda #$02
        sta SquareFx
        jsr drop
        dec lives
        jsr showscore
        lda lives
        bne draw
        inc over
        lda #1
        sta EventMusic

draw:   lda facing
        sta look
        lda mario
        sta px
        lda #GROUND
        sta py
        ldy #0
        jsr figure
        lda over
        bne nofood
        sta look
        lda foodx
        sta px
        lda foody
        sta py
        ldy #8
        jsr figure
nofood: jmp main

drop:   jsr random              ; somewhere new, at the top
        cmp #232
        bcs drop
        sta foodx
        lda #32
        sta foody
        rts

showscore: lda #2
        sta row
        lda #10
        sta column
        lda score
        jsr number
        lda #27
        sta column
        lda lives
        jmp put

figures: .byte $3A,0,$37,0,$4F,0,$4F,$40  ; Mario
        .byte $76,2,$77,2,$78,2,$79,2     ; a mushroom
rock:   .byte $B4,$B6,$B5,$B7
words:  .text "SCORE            LIVES"
wordsend:
palette: .byte $22,$30,$30,$30, $22,$36,$17,$0F, $22,$30,$21,$0F, $22,$27,$17,$0F
        .byte $22,$16,$27,$18, $22,$1A,$30,$27, $22,$16,$30,$27, $22,$0F,$36,$17
