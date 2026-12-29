; Typed in one instruction a frame. Takes a byte for every read of the pads:
; pad two says where after $8E it goes, pad one is the byte. A zero ends it,
; and what follows at $8E is the program it has just put there.
ReadJoypads = $8E5C
Pad1 = $06FC
Pad2 = $06FD

next:   jsr ReadJoypads
        ldx Pad2
        lda Pad1
        sta $8E,x
        bne next
