; Your own words, and goombas.
.include "console.inc"
.include "screen.inc"

frame  = $10
x      = $11
flip   = $12
count  = $13

setup:  lda #$21                ; the text, in the middle of row 13
        sta PPUADDR
        lda #32-textend+text
        lsr a
        ora #$A0
        sta PPUADDR
        ldx #0
letter: lda text,x
        sta PPUDATA
        inx
        cpx #textend-text
        bne letter

        lda #$23                ; the ground
        sta PPUADDR
        lda #$40
        sta PPUADDR
        jsr ground
        jsr ground
        lda #$23
        sta PPUADDR
        lda #$F0
        sta PPUADDR
        ldy #16
        lda #$55
brown:  sta PPUDATA
        dey
        bne brown
        lda #$40
        sta AreaMusic
        rts

ground: ldx #0
row1:   lda #$B4
        sta PPUDATA
        lda #$B6
        sta PPUDATA
        inx
        cpx #16
        bne row1
row2:   lda #$B5
        sta PPUDATA
        lda #$B7
        sta PPUDATA
        dex
        bne row2
        rts

main:   jsr vblank
        lda #$3F                ; the next colour every eight frames
        sta PPUADDR
        lda #1
        sta PPUADDR
        lda frame
        lsr a
        lsr a
        lsr a
        and #7
        tax
        lda rainbow,x
        sta PPUDATA
        lda #0
        sta PPUADDR
        sta PPUADDR

        sta OAMADDR
        lda frame
        sta x
        and #8                  ; a goomba walks by looking in the mirror
        asl a
        asl a
        asl a
        sta flip
        lda #4
        sta count
next:   jsr goomba
        lda x
        clc
        adc #64
        sta x
        dec count
        bne next
        jsr shown
        inc frame
        jmp main

goomba: ldx #0
        lda flip
        beq part
        ldx #4
part:   txa
        and #3
        tay
        lda #191
        cpy #2
        bcc upper
        lda #199
upper:  sta OAMDATA
        lda tiles,x
        sta OAMDATA
        lda flip
        ora #3
        sta OAMDATA
        tya
        and #1
        asl a
        asl a
        asl a
        clc
        adc x
        sta OAMDATA
        inx
        cpy #3
        bne part
        rts

tiles:   .byte $70,$71,$72,$73, $71,$70,$73,$72
rainbow: .byte $30,$38,$28,$27,$26,$25,$35,$33
palette: .byte $22,$30,$30,$30, $22,$36,$17,$0F, $22,$30,$21,$0F, $22,$27,$17,$0F
         .byte $22,$16,$27,$18, $22,$1A,$30,$27, $22,$16,$30,$27, $22,$0F,$36,$17
text:    .data TEXT
textend:
