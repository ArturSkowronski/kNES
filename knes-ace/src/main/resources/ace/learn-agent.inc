; The agent of smb1-ace-rl, see learn.txt, in the bytes that the game leaves alone. Look at
; the original's src/rl_agent.asm to read it: this is what is left after cutting it up.
; Those holes were checked by watching every write of the game during 97 runs of 80 lives.

BlockPtr         = $06
FrameCounter     = $09
GameEngineSub    = $0E
PlayerState      = $1D
PlayerX          = $86
PlayerY          = $CE
DigitModifier    = $0134
VramBuffer       = $0301
VramControl      = $0773
PlayerRelX       = $03AD
EnemyRelX        = $03AE
SpriteShuffle    = $06E0
SavedJoypad1     = $06FC
Lives            = $075A
AreaNumber       = $0760
OperModeTask     = $0772
PlayerXFraction  = $0400
Random           = $07A7
EpisodeTens      = $07F3
InitScores       = $8307
DigitsMath       = $8F5F
InitArea         = $8FE9
WipeDown         = $90D4
WipePage     = $90D2
ContinueGame     = $9264
GameMode         = $AEDC
UpdateNumber     = $BC36
BlockCollision   = $E3EE
ENEMY_LOOK   = 40
WALL_POINT   = $17
HIGH_LINE    = $90
SLACK        = 8
LIVING       = 8
TERMINAL     = $80
Pads         = $AC22
Explore      = $B42F
state  = $64
best   = $65
temp   = $66
record = $67
prev   = $69
pad    = $6A
lastx  = $6B
QBASE  = $0100

piece1:
.phase $0101
Update:
        ldx prev
        adc QBASE,x
        jmp Go16
.dephase
piece1end:

piece2:
.phase $013A
Go14:
        lda Pads,x
        jmp Go15
.dephase
piece2end:

piece3:
.phase $0180
Go13:
        rol a
        sta state
        ldy #WALL_POINT
        jsr BlockCollision
        cmp #1
        rol state
        ldy #$B0
        lda (BlockPtr),y
        cmp #1
        lda state
        rol a
        asl a
        asl a
        tax
        ldy #3
        lda #0
Scan:
        cmp QBASE,x
        bcs Next
        lda QBASE,x
        stx best
Next:
        inx
        dey
        bpl Scan
        sta temp
        lsr a
        lsr a
        lsr a
        sbc temp
        sta temp
        lda PlayerX
        tay
        sbc lastx
        sty lastx
        adc #SLACK
        lsr a
        lsr a
        lsr a
        sbc temp
        adc #LIVING
        jsr Update
        ldy EpisodeTens
        lda Random
        and Explore,y
        bne Greedy
        lda Random+1
        and #3
        eor best
        bne Chosen
Greedy:
        lda best
Chosen:
        sta prev
        and #3
        tax
        jmp Go14
.dephase
piece3end:

.org $040D
Go6:
        jsr UpdateNumber
Leave:
        lda #OPERMODE
        sta OperMode
        rts

.org $0423
Go5:
        jsr InitArea
        bne Leave

.org $042C
Go15:
        sta pad
        and #$7F
        bpl Drive

.org $0440
Go10:
        sbc record
        bmi NoGain
        bpl Go11

.org $0449
Go3:
        jsr WipeDown
        inx
        jmp Go4

.org $0451
Go8:
        lda PlayerX
        jmp Go9

.org $0457
Hold:
        lda pad
Drive:
        sta SavedJoypad1
        jsr GameMode
        lda VramBuffer
        ora VramControl
        bne Leave
        lda #$13
        bne Go6

.org $0471
Go11:
        sty record
        sta DigitModifier+5
        ldy #$11
        jsr DigitsMath
NoGain:
        lda GameEngineSub
        eor #8
        ora PlayerState
        jmp Go12

.org $0485
Go7:
        ldx OperModeTask
        beq Boundary
        and FrameCounter
        bne Hold
        beq Go8

.org $04A2
Go2:
        sta SpriteShuffle
        sta BlockPtr
        inx
        ldy #$5F
        bne Go3

.org $04D0
Go12:
        bne Hold
        lda EnemyRelX
        sbc PlayerRelX
        cmp #ENEMY_LOOK
        lda #1
        rol a
        ldx PlayerY
        cpx #HIGH_LINE
        jmp Go13

.org $04F4
Boundary:
        lsr AreaNumber
        lda #TERMINAL
        ror a
        jsr Update
        jmp Go0

.org $06AE
Go1:
        jsr InitScores
        sta PlayerXFraction
        jmp Go2

.org $06B8
Go16:
        ror a
        sec
        bcs Go17

.org $06BD
Go0:
        inc DigitModifier+5
        ldy #$1D
        jsr DigitsMath
        ldx #$0B
        bne Go1

.org $06D8
Go17:
        adc QBASE,x
        jmp Go18

.org $0761
Go18:
        ror a
        sta QBASE,x
        rts
; The game calls one of these two, the second in the dump the original was made for. A is
; the high byte of where it jumps to, so it always branches.
        bne Start               ; $0766

.org $077B
Start:
        lsr a
        jmp Go7

.org $07CB
Go4:
        jsr WipePage
        lda #8
        sta Lives
        lda #40
        sta record
        jsr ContinueGame
        jmp Go5

.org $07FB
Go9:
        tay
        jmp Go10

.org $076B
        bne Start
