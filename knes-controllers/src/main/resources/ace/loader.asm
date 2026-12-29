; Fills $0200-$07FF from the pads, two bytes a read, and jumps to $0201.
; It goes in through the receiver, so it cannot contain a zero byte.
page = $82                      ; a pointer, over the receiver, which is done
one  = $84
two  = $85

.org $8E
        ldx #1
        dex
        stx $2008               ; $2000 by another name: no more NMI
        stx $2001
        stx page
        lda #2
        sta page+1
        ldy #1
        dey
byte:   lda #1
        sta $4016
        lsr a
        sta $4016
        ldx #8
bit:    lda $4016
        lsr a
        rol one
        lda $4017
        lsr a
        rol two
        dex
        bne bit
        lda one
        sta (page),y
        iny
        lda two
        sta (page),y
        iny
        bne byte
        inc page+1
        lda page+1
        cmp #8
        bne byte
        jmp $0201
