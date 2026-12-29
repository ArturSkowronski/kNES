; Starts Super Mario Bros. again, our way, and stays inside it.
;
; The game does all its work in the NMI and leaves the main program in an endless loop.
; We put our own loop there instead: `everyframe` runs once a frame, after the game has
; had its turn. It lives at $0160, in the one part of RAM the game never clears, so it
; survives a death, a new level and the title screen.
;
; A payload gives WORLD, LEVEL and AREA, counted from zero, and two routines:
;   setup       runs once, with the game's memory clean
;   everyframe  runs every frame. It must be over before the next NMI, which does not
;               keep the registers, and it ends with rts.
.include "console.inc"

FrameCounter = $09
ABbuttons    = $0A              ; A is bit 7, B is bit 6
EnemyFlag    = $0F              ; five of them
EnemyId      = $16              ; five of them
PlayerState  = $1D              ; 0 on the ground, 1 jumping, 2 falling
PlayerYSpeed = $9F
PlayerYHigh  = $B5              ; 1 on the screen, 0 above it
PlayerY      = $CE
SwimmingFlag = $0704
PlayerSize   = $0754            ; 0 big, 1 small
PlayerStatus = $0756            ; 0 small, 1 big, 2 fire
Lives        = $075A
LevelNumber  = $075C
WorldNumber  = $075F
AreaNumber   = $0760
OperModeTask = $0772
ScreenOff    = $0774
CtrlMirror   = $0778

SpritesOff   = $8220
ClearScreens = $8E19
WriteCtrl    = $8EED
LoadAreaPtr  = $9C03

.org $0500
start:  ldx #$FF
        txs
        inx
        stx PPUCTRL
        stx PPUMASK
        txa
clear:  sta $00,x
        sta $0200,x
        sta $0300,x
        sta $0400,x
        sta $0600,x
        sta $0700,x
        inx
        bne clear
        ldx #$2F
stack:  sta $0100,x
        dex
        bpl stack

        ldx #0
move:   lda resident,x
        sta $0160,x
        inx
        cpx #residentend-resident
        bne move

        ; what the game does at power-on
        lda #0
        sta $4011
        lda #$A5
        sta $07FF
        sta $07A7
        lda #$0F
        sta $4015
        lda #$06
        sta PPUMASK
        jsr SpritesOff
        jsr ClearScreens
        inc ScreenOff

        ; and what it does when Start is pressed
        lda #WORLD
        sta WorldNumber
        lda #LEVEL
        sta LevelNumber
        lda #AREA
        sta AreaNumber
        jsr LoadAreaPtr
        inc $075D
        inc $0764
        inc $0757
        lda #2
        sta Lives
        sta $0761
        lda #1
        sta PlayerSize
        sta OperMode
        jsr setup
        jmp $0160

resident:
.phase $0160
        lda #0                  ; the rest of us goes: the game wants this page
        tax
wipe:   sta $0500,x
        inx
        bne wipe
        lda CtrlMirror
        ora #$80
        jsr WriteCtrl
forever: lda FrameCounter
same:   cmp FrameCounter
        beq same
        jsr everyframe
        jmp forever
