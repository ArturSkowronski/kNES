; What most games need: the pads, sprites, tiles, numbers, chance. For programs that take the
; whole console; include it after console.inc and screen.inc.
;
; It keeps $B8-$BA and $C0-$EF of the zero page, and the page at $0600. Its own labels begin with k_.
; You need a table `figures`, even an empty one, and `jsr kitsetup` first thing in `setup`.
queue   = $C0                   ; tiles to draw, three bytes each, ten of them
row     = $DE                   ; where `put` draws, 0-29
column  = $DF                   ; 0-31
pad     = $E0                   ; two: what is held. A $80, B $40, Select $20, Start $10,
fresh   = $E2                   ; two: what has just gone down.  Up 8, Down 4, Left 2, Right 1
k_was   = $E4
frame   = $E6
seed    = $E7                   ; two
look    = $E9                   ; attributes for `sprite` and `figure`: $40 looks the other way
px      = $EA                   ; the place of a figure, and one side of `hit`
py      = $EB
qx      = $EC                   ; the other side of `hit`
qy      = $ED
spot    = $EE                   ; the next free place in `sprites`
queued  = $EF
k_from  = $B8
k_attr  = $B9
k_side  = $BA
sprites = $0600
.reserve sprites,256
SquareFx = $FF                  ; $80 jump, $02 bump, $04 stomp, $08 kick

kitsetup: lda #$5A
        sta seed
k_hide: ldx #0                  ; every sprite below the screen
        stx spot
        lda #$F8
k_next: sta sprites,x
        inx
        inx
        inx
        inx
        bne k_next
        rts

; Once a frame, at the top of `main`: shows what was drawn since the last time and reads the
; pads. After it there are no sprites; draw them all again.
nextframe: jsr vblank
        lda #0
        sta OAMADDR
        lda #>sprites
        sta OAMDMA
        ldx #0
k_tile: cpx queued
        beq k_drawn
        lda queue,x
        sta PPUADDR
        lda queue+1,x
        sta PPUADDR
        lda queue+2,x
        sta PPUDATA
        inx
        inx
        inx
        bne k_tile
k_drawn: lda #0
        sta queued
        jsr shown
        inc frame
        jsr k_hide
        lda pad
        sta k_was
        lda pad+1
        sta k_was+1
        lda #1
        sta JOY1
        lsr a
        sta JOY1
        ldx #8
k_bit:  lda JOY1
        lsr a
        rol pad
        lda JOY1+1
        lsr a
        rol pad+1
        dex
        bne k_bit
        ldx #1
k_new:  lda k_was,x
        eor #$FF
        and pad,x
        sta fresh,x
        dex
        bpl k_new

; A is any number from 0 to 255. Leaves X and Y alone.
random: lda seed
        asl a
        rol seed+1
        bcc k_even
        eor #$2D
k_even: sta seed
        eor seed+1
        rts

; One tile of 8 by 8: A is which, X how far right, Y how far down. Leaves X alone.
sprite: pha
        tya
        ldy spot
        sec
        sbc #1
        sta sprites,y
        pla
        sta sprites+1,y
        lda look
        sta sprites+2,y
        txa
        sta sprites+3,y
        iny
        iny
        iny
        iny
        sty spot
        rts

; Four tiles, 16 by 16, at px and py. Y is where in `figures` they are: a tile and its
; attributes for each, upper left, upper right, lower left, lower right.
figure: sty k_from
        lda look
        asl a
        asl a
        lda #0
        tax
        adc #0
        sta k_side
k_part: ldy k_from
        lda figures,y
        pha
        lda figures+1,y
        eor look
        sta k_attr
        iny
        iny
        sty k_from
        txa
        clc
        adc k_side
        tay
        lda k_right,y
        clc
        adc px
        ldy spot
        sta sprites+3,y
        pla
        sta sprites+1,y
        lda k_attr
        sta sprites+2,y
        lda py
        clc
        adc k_down,x
        sta sprites,y
        iny
        iny
        iny
        iny
        sty spot
        inx
        cpx #4
        bne k_part
        rts
k_right: .byte 0,8,0,8,0
k_down: .byte $FF,$FF,7,7

; Puts background tile A at row and column, with the next frame, and moves column on by one.
; Ten in a frame; more are lost. Leaves Y alone.
put:    ldx queued
        cpx #30
        bcs k_full
        sta queue+2,x
        lda row
        lsr a
        lsr a
        lsr a
        ora #$20
        sta queue,x
        lda row
        asl a
        asl a
        asl a
        asl a
        asl a
        ora column
        sta queue+1,x
        inx
        inx
        inx
        stx queued
k_full: inc column
        rts

; Puts the number in A there, as three digits.
number: ldy #0
k_100:  cmp #100
        bcc k_10s
        sbc #100
        iny
        bne k_100
k_10s:  jsr k_digit
k_10:   cmp #10
        bcc k_1s
        sbc #10
        iny
        bne k_10
k_1s:   jsr k_digit
        jmp put
k_digit: pha
        tya
        jsr put
        pla
        ldy #0
        rts

; Carry is set if the figures at px,py and at qx,qy touch.
hit:    lda px
        sec
        sbc qx
        jsr k_near
        bcs k_apart
        lda py
        sec
        sbc qy
        jsr k_near
        bcs k_apart
        sec
        rts
k_apart: clc
        rts
k_near: bcs k_plus
        eor #$FF
        adc #1
k_plus: cmp #13
        rts
