; Pong. Mario on the left, Luigi on the right, and a shell between them. The console plays
; Luigi until somebody presses up or down on the second pad.
.include "console.inc"
.include "screen.inc"

JOY2   = $4017
SquareFx = $FF                  ; $02 bump, $08 kick
TOP    = 48                     ; the first line below the upper wall
FLOOR  = 208                    ; and the lower wall
NEAR   = 152                    ; where Luigi starts to look
LAST   = 7                      ; points to win

frame  = $10
pady   = $11                    ; two: how far down they stand
score  = $13                    ; two
pad    = $15                    ; two
human  = $17                    ; not zero once somebody holds the second pad
x      = $18                    ; the shell: a fraction, then the pixel
y      = $1A
vx     = $1C                    ; what a frame adds to that
vy     = $1E
pace   = $20                    ; how fast it goes sideways, without the sign
wait   = $22                    ; frames until the shell is let go
over   = $23
aim    = $24                    ; where Luigi wants it to hit him
seed   = $25
who    = $26
top    = $27
tile   = $28
part   = $29
sprites = $0600                 ; a page of its own

setup:  lda #$F8
hidden: sta sprites,x
        inx
        bne hidden
        lda #$20
        sta PPUADDR
        lda #$44
        sta PPUADDR
name:   lda names,x
        sta PPUDATA
        inx
        cpx #namesend-names
        bne name

        lda #$20                ; the walls
        ldx #$80
        jsr wall
        lda #$23
        ldx #$40
        jsr wall

        lda #%00000100          ; and the net, down the screen
        sta PPUCTRL
        ldx #15
        ldy #0
        jsr net
        ldx #16
        ldy #1
        jsr net
        lda #0
        sta PPUCTRL

        lda #$23
        sta PPUADDR
        lda #$C8
        sta PPUADDR
        ldy #56
        lda #$FF
gold:   sta PPUDATA
        dey
        bne gold

        lda #112
        sta pady
        sta pady+1
        lda #$5A
        sta seed
        lda #1
        sta AreaMusic
        jmp serve               ; X is not zero: Luigi gets the first one

wall:   sta PPUADDR
        stx PPUADDR
        ldy #0
        jsr bricks
        ldy #2
bricks: ldx #16
brick:  lda block,y
        sta PPUDATA
        lda block+1,y
        sta PPUDATA
        dex
        bne brick
        rts

net:    lda #$20
        sta PPUADDR
        txa
        ora #$C0
        sta PPUADDR
        ldx #5
knot:   lda coin,y
        sta PPUDATA
        lda coin+2,y
        sta PPUDATA
        lda #BLANK
        sta PPUDATA
        sta PPUDATA
        dex
        bne knot
        rts

main:   jsr vblank
        lda #0
        sta OAMADDR
        lda #>sprites
        sta OAMDMA
        lda #$20
        sta PPUADDR
        lda #$4A
        sta PPUADDR
        lda score
        sta PPUDATA
        lda #$20
        sta PPUADDR
        lda #$53
        sta PPUADDR
        lda score+1
        sta PPUDATA
        ldy over
        beq noword
        lda #$21                ; who has won
        sta PPUADDR
        lda #$AA
        sta PPUADDR
        ldx #11
word:   lda wins-1,y
        sta PPUDATA
        iny
        dex
        bne word
noword: jsr shown

        inc frame
        jsr random
        jsr readpads
        lda over
        beq playing
        lda pad                 ; Start plays again, on either pad
        ora pad+1
        and #$10
        beq still
        jmp start
playing: ldx #0
        jsr walk
        inx
        lda pad+1
        and #$0C
        beq nobody
        sta human
nobody: lda human
        beq machine
        jsr walk
        jmp moved
machine: jsr think
moved:  lda wait
        beq fly
        dec wait
        jmp still
fly:    jsr shell
still:  jsr show
        jmp main

readpads: lda #1
        sta JOY1
        lsr a
        sta JOY1
        ldx #8
button: lda JOY1
        lsr a
        rol pad
        lda JOY2
        lsr a
        rol pad+1
        dex
        bne button
        rts

random: lda seed
        asl a
        bcc even
        eor #$1D
even:   sta seed
        rts

; Moves player X as pad X says.
walk:   lda pad,x
        and #$08
        beq notup
        lda #$FD
        jsr move
notup:  lda pad,x
        and #$04
        beq stay
        lda #3
move:   clc
        adc pady,x
        cmp #TOP
        bcs below
        lda #TOP
below:  cmp #FLOOR-32
        bcc above
        lda #FLOOR-32
above:  sta pady,x
stay:   rts

; Luigi without a player: to where the shell is once it is near, or else to the middle.
; He is slower than a player, so a fast shell gets past him.
think:  lda #112
        ldy vx+1
        bmi want
        ldy x+1
        cpy #NEAR
        bcc want
        lda y+1
        clc
        adc aim
want:   sec
        sbc pady,x
        beq stay
        bcs down
        cmp #$FE
        bcs stay
        lda #$FE
        bne move
down:   cmp #2
        bcc stay
        lda #2
        bne move

; Puts the shell in the middle. It goes left if X is zero, or else right.
serve:  lda #0
        sta x
        sta y
        sta pace
        sta vx
        lda #120
        sta x+1
        lda #2
        sta pace+1
        cpx #0
        bne right
        lda #$FE
right:  sta vx+1
        lda seed
        and #$3F
        ora #$40
        sta y+1
        lda seed
        and #1
        clc
        adc #2                  ; not steeply
        jsr bend
        lda #60
        sta wait
        rts

; Off a player, at place A of six down his body.
bend:   tay
        lda bendlow,y
        sta vy
        lda bendhigh,y
        sta vy+1
        lda seed                ; the next one Luigi takes somewhere else
        and #$1F
        sec
        sbc #24
        sta aim
        rts

turn:   sec
        lda #0
        sbc $00,x
        sta $00,x
        lda #0
        sbc $01,x
        sta $01,x
        rts

shell:  ldx #0
        jsr go
        ldx #2
        jsr go

        lda y+1                 ; the walls
        ldy vy+1
        bmi rising
        cmp #FLOOR-16
        bcc inside
        lda #FLOOR-16
        bne bounce
rising: cmp #TOP
        bcs inside
        lda #TOP
bounce: sta y+1
        ldx #vy
        jsr turn
        lda #$02
        sta SquareFx

inside: ldx #0                  ; the players
        lda x+1
        ldy vx+1
        bpl toright
        cmp #4
        bcc missed
        cmp #18
        bcc flies
        cmp #31
        bcc reach
flies:  rts
toright: inx
        cmp #240
        bcs missed
        cmp #222
        bcs flies
        cmp #210
        bcc flies
reach:  lda y+1
        clc
        adc #15
        sec
        sbc pady,x
        bcc flies               ; over his head
        cmp #47
        bcs flies               ; under his feet
        lsr a
        lsr a
        lsr a
        jsr bend
        lda pace                ; faster each time, up to four pixels a frame
        clc
        adc #$20
        sta pace
        bcc same
        inc pace+1
same:   lda pace+1
        cmp #4
        bcc slow
        lda #0
        sta pace
slow:   lda pace
        sta vx
        lda pace+1
        sta vx+1
        cpx #0
        beq kick
        ldx #vx
        jsr turn
kick:   lda #$08
        sta SquareFx
        rts

missed: txa                     ; player X did: the other one scores, and he gets the next
        eor #1
        tay
        lda #1
        sta Square2Fx
        clc
        adc score,y
        sta score,y
        cmp #LAST
        bne again
        lda winner,y
        sta over
        lda #$20
        sta EventMusic
        lda #$F8
        sta y+1
        rts
again:  jmp serve

go:     lda x,x
        clc
        adc vx,x
        sta x,x
        lda x+1,x
        adc vx+1,x
        sta x+1,x
        rts

; The sprites, for the next vertical blank.
show:   ldy #0
        ldx #0
        jsr body
        ldx #1
        jsr body
        ldx #3
corner: lda y+1
        clc
        adc downof,x
        sta sprites,y
        lda shape,x
        sta sprites+1,y
        lda mirror,x
        sta sprites+2,y
        lda x+1
        clc
        adc rightof,x
        sta sprites+3,y
        jsr next
        dex
        bpl corner
        rts

body:   stx who
        lda pady,x
        sec
        sbc #1
        sta top
        lsr a
        lsr a
        lsr a
        and #3
        tax
        lda steps,x
        sta tile
        lda #0
        sta part
piece:  ldx who
        lda top
        sta sprites,y
        lda tile
        sta sprites+1,y
        lda dress,x
        sta sprites+2,y
        lda part
        and #1
        asl a
        asl a
        asl a
        eor place,x
        sta sprites+3,y
        jsr next
        inc tile
        inc part
        lda part
        lsr a
        bcs piece
        lda top
        adc #8
        sta top
        lda part
        cmp #8
        bne piece
        rts

next:   iny
        iny
        iny
        iny
        rts

bendlow:  .byte $80,$80,$80,$80,$80,$80
bendhigh: .byte $FD,$FE,$FF,$00,$01,$02
winner: .byte 1,12
steps:  .byte 0,8,16,8
dress:  .byte 0,$43
place:  .byte 16,232
shape:  .byte $6E,$6E,$6F,$6F
mirror: .byte 1,$41,1,$41
downof: .byte $FF,$FF,7,7
rightof: .byte 0,8,0,8
block:  .byte $AB,$AD,$AC,$AE
coin:   .byte $A5,$A6,$A7,$A8

.org sprites                    ; the program must be over by here
        .byte $F8
.org $0700
names:  .text "MARIO            LUIGI"
namesend:
wins:   .text "MARIO WINS!LUIGI WINS!"
palette: .byte $0F,$30,$30,$30, $0F,$36,$17,$0F, $0F,$30,$21,$0F, $0F,$27,$17,$07
         .byte $0F,$16,$27,$18, $0F,$1A,$30,$27, $0F,$16,$30,$27, $0F,$30,$27,$19
