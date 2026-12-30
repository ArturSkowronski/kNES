.include "console.inc"
.include "screen.inc"
.include "kit.inc"

TOP     = 2
LEFT    = 6
BLOCK   = $47
GROUND  = 192            ; Mario's y when he stands on the ground
FINISH  = 160            ; where he stands at the end

mx      = $10
my      = $11
tx      = $12
ty      = $13
k       = $14            ; frames left of a hop
lr      = $15            ; row of the logo, 23 is the lowest
lc      = $16            ; column of the logo
dir     = $17
vy      = $19
t       = $1A
pose    = $1B

setup:  jsr kitsetup
        lda #$23
        sta PPUADDR
        lda #$40
        sta PPUADDR
        ldx #0
ground: txa
        and #32
        lsr a
        lsr a
        lsr a
        lsr a
        sta t
        txa
        and #1
        ora t
        tay
        lda soil,y
        sta PPUDATA
        inx
        cpx #128
        bne ground
        lda #$23
        sta PPUADDR
        lda #$F0
        sta PPUADDR
        ldx #0
brown:  lda #$50
        cpx #8
        bcc upper
        lda #$05
upper:  sta PPUDATA
        inx
        cpx #16
        bne brown
        rts

; ---- he runs in
main:   lda #GROUND
        sta my
        lda #12
        sta t
begin:  ldy #0
        jsr show
        dec t
        bne begin
        lda #36
        sta t
runin:  inc mx
        inc mx
        jsr running
        dec t
        bne runin

; ---- the logo, from the bottom up, there and back
        lda #23
        sta lr
        lda #1
        sta dir
rows:   ldx #0
        lda dir
        bpl first
        ldx #10
first:  stx lc
cols:   jsr isblock
        beq empty
        jsr place
empty:  lda lc
        clc
        adc dir
        sta lc
        cmp #11
        bcc cols
        lda dir
        eor #$FE
        sta dir
        dec lr
        bpl rows

; ---- he jumps down and stands next to it
        lda #0
        sta look
        sta vy
        sta t
fall:   lda mx
        cmp #FINISH
        bcs there
        inc mx
        inc mx
there:  lda my
        clc
        adc vy
        cmp #GROUND
        bcc air
        lda #GROUND
air:    sta my
        inc t
        lda t
        and #3
        bne same
        inc vy
same:   ldy #32
        jsr show
        lda my
        cmp #GROUND
        bne fall
        lda mx
        cmp #FINISH
        bcc fall
        lda #24
        sta t
rest:   ldy #0
        jsr show
        dec t
        bne rest

; ---- he looks at us and says it, a letter at a time
        lda #20
        sta t
looks:  ldy #40
        jsr show
        dec t
        bne looks
        lda #20
        sta row
        lda #18
        sta column
        ldx #0
say:    stx lc
        lda words,x
        bne letter
        lda #22
        sta row
        lda #19
        sta column
        bne next
letter: cmp #$FF
        beq done
        jsr put
        lda #4
        sta t
slow:   ldy #40
        jsr show
        dec t
        bne slow
next:   ldx lc
        inx
        bne say
done:   ldy #40
        jsr show
        lda fresh
        and #$10
        beq done
        jmp start

; ---- Z: is there a block at lr, lc
isblock: ldy lr
        lda lc
        cmp #6
        bcc lefthalf
        eor #$FF        ; the logo is the same from both sides: 10-c
        adc #10
lefthalf: tax
        lda logo,y
        and bit,x
        rts

; ---- hop there in six frames and put the block under his feet
place:  lda lc
        asl a
        asl a
        asl a
        clc
        adc #LEFT+LEFT+LEFT+LEFT+LEFT+LEFT+LEFT+LEFT-4
        sta tx
        lda lr
        asl a
        asl a
        asl a
        sta ty
        lda tx
        cmp mx
        beq faced
        lda #0
        bcs right
        lda #$40
right:  sta look
faced:  lda #6
        sta k
hop:    lda tx
        ldx #0
        jsr step
        lda ty
        ldx #1
        jsr step
        ldy #32
        lda k
        cmp #1
        bne flying
        lda lr
        clc
        adc #TOP
        sta row
        lda lc
        clc
        adc #LEFT
        sta column
        lda #BLOCK
        jsr put
        lda #$02
        sta SquareFx
        ldy #8
flying: jsr show
        dec k
        bne hop
        rts

; ---- moves mx (X=0) or my (X=1) one k-th of the way to A
step:   sec
        sbc mx,x
        bcs onward
        eor #$FF
        adc #1
        jsr divide
        eor #$FF
        clc
        adc #1
        jmp moved
onward: jsr divide
moved:  clc
        adc mx,x
        sta mx,x
        rts
divide: ldy #0
more:   cmp k
        bcc enough
        sbc k
        iny
        bne more
enough: tya
        rts

; ---- the three steps of running
running: inc pose
        lda pose
        and #12
        asl a
        cmp #24
        bne legs
        lda #8
legs:   clc
        adc #8
        tay

; ---- draws figure Y at mx, my and waits for the frame
show:   lda mx
        sta px
        ldx k
        lda my
        sec
        sbc arc,x
        beq roof
        bcs under
roof:   lda #1
under:  sta py
        jsr figure
        jmp nextframe

words:  .text "THANK YOU"
        .byte 0
        .text "VISDOM!"
        .byte $FF
        .org $0700
figures: .byte $3A,0, $37,0, $4F,0, $4F,$40
        .byte $32,0, $33,0, $34,0, $35,0
        .byte $36,0, $37,0, $38,0, $39,0
        .byte $3A,0, $37,0, $3B,0, $3C,0
        .byte $32,0, $41,0, $42,0, $43,0
        .byte $9E,0, $9E,$40, $9F,0, $9F,$40

; logo.txt, the left six columns of each row
logo:   .byte $04,$0E,$0E,$1F,$1F,$1F,$9F,$BF,$DF,$6E,$71,$5B
        .byte $6E,$35,$2E,$39,$11,$1B,$0E,$1B,$11,$1B,$0E,$04

; only the first two sets of each half are colours that show; small tables fill the rest
palette: .byte $0F,$30,$30,$00, $0F,$36,$17,$0F
arc:    .byte 0,0,6,10,11,10,6,0
        .byte $0F,$16,$27,$18
soil:   .byte $B4,$B6,$B5,$B7
bit:    .byte $80,$40,$20,$10,$08,$04,0,0
