; For programs that take the whole console: a clean screen, and the end of a frame.
OAMADDR = $2003
OAMDATA = $2004
BLANK   = $24
.reserve OperMode,$90           ; what the sound engine works with is there

.org $0204
start:  ldx #$FF
        txs
        inx
        stx PPUCTRL
        stx PPUMASK
        stx $4010
        lda #$0F
        sta $4015
        txa                     ; the zero page is ours, and the sound engine's end of it
zero:   sta $00,x
        inx
        bne zero
        inc OperMode
wait1:  bit PPUSTATUS
        bpl wait1

        lda #$20                ; both nametables: blank tiles, attributes 0
        sta PPUADDR
        stx PPUADDR
        ldy #8
        lda #BLANK
fill:   sta PPUDATA
        inx
        bne fill
        dey
        bne fill
        lda #$23
        sta PPUADDR
        lda #$C0
        sta PPUADDR
        ldy #64
        txa
attrs:  sta PPUDATA
        dey
        bne attrs

        lda #$3F
        sta PPUADDR
        stx PPUADDR
colour: lda palette,x
        sta PPUDATA
        inx
        cpx #32
        bne colour

        lda #0                  ; every sprite below the screen
        sta OAMADDR
        tax
        lda #$F8
hide:   sta OAMDATA
        inx
        bne hide
        jsr setup
        lda #%00011110
        sta PPUMASK
        jmp main

; Waits for the vertical blank. What draws comes right after it, then `shown`.
vblank: bit PPUSTATUS
        bpl vblank
        rts

shown:  lda #0
        sta PPUSCROLL
        sta PPUSCROLL
        lda #%00010000          ; background tiles at $1000, no NMI
        sta PPUCTRL
        jmp SoundEngine
