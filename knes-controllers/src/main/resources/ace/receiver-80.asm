; What the tapes of smb_player type in at $80, for the bytes after it to talk to: one byte
; for every read of the pads, on pad one, with no help from the game. It fills
; $0200-$02FF and starts it.
JOY1 = $4016
byte = $00

        ldx #0
next:   lda #1
        sta JOY1
        sta byte                ; the bit that falls out after eight
        lsr a
        sta JOY1
bit8:   lda JOY1
        lsr a
        rol byte
        bcc bit8
        lda byte
        sta $0200,x
        inx
        bne next
        jmp $0200
