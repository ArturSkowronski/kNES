; What the rickroll (cut.r08) types in at $40, for the bytes after it to talk to: one
; byte for every read of the pads, on pad two. It fills $0200-$02FF and starts it.
ReadJoypads = $8E5C             ; leaves pad two in A and zero in Y
LastPad2    = $074B             ; what the game drops Start and Select by; so it does not

next:   jsr ReadJoypads
        sty LastPad2
store:  sta $0200               ; the address counts itself up
        inc store+1
        bne next
        jmp $0200
