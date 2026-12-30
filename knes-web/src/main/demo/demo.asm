; The cartridge the web emulator starts with: walk around, catch coins, hear a blip.
; It exists so that a fresh deployment has something to run that may be given away,
; and so that the picture, the sound and the pad can be tried without a game at hand.
;
; Assembled by knes.controllers.ace.Assembler into webapp/roms/demo.nes; DemoRomTest
; checks that the two agree, and says how to write the file again.
; Letters are at the tiles Super Mario Bros. has them, because that is where .text looks.

px = $00       ; the player's left and top edge
py = $01
cx = $02       ; the coin's
cy = $03
pad = $04      ; A B Select Start Up Down Left Right, from bit 7 to bit 0
frame = $05    ; counts NMIs
seed = $06
tens = $07
ones = $08
oam = $0200

; ---- iNES header: one 16 KB program bank, one 8 KB tile bank, mapper 0
  .org $BFF0
  .byte $4E, $45, $53, $1A, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0

  .org $C000
reset:
  sei
  cld
  ldx #$40
  stx $4017      ; no frame interrupts
  ldx #$FF
  txs
  inx
  stx $2000
  stx $2001
  stx $4010
warm1:
  bit $2002
  bpl warm1
  txa
clear:
  sta $00,x
  inx
  bne clear
  lda #$FF       ; every sprite below the screen
hide:
  sta oam,x
  inx
  bne hide
warm2:
  bit $2002
  bpl warm2

  lda #$3F
  sta $2006
  stx $2006
colors:
  lda palette,x
  sta $2007
  inx
  cpx #32
  bne colors

  lda #$20       ; a screen of blanks...
  sta $2006
  ldx #0
  stx $2006
  lda #$24
  ldy #4
blank:
  sta $2007
  inx
  bne blank
  dey
  bne blank
  lda #$23       ; ...all in the first palette
  sta $2006
  lda #$C0
  sta $2006
  lda #0
  ldx #64
attributes:
  sta $2007
  dex
  bne attributes

next:            ; X is 0 here
  lda strings,x
  beq started
  sta $2006
  inx
  lda strings,x
  sta $2006
  inx
  ldy strings,x
  inx
letter:
  lda strings,x
  sta $2007
  inx
  dey
  bne letter
  beq next

started:
  lda #120
  sta px
  lda #140
  sta py
  sta seed
  lda #176
  sta cx
  lda #96
  sta cy
  lda #%00000001 ; the first pulse channel
  sta $4015
  lda #%10000000 ; NMI on
  sta $2000

main:
  lda frame
wait:
  cmp frame
  beq wait

  lda #1
  sta $4016
  lda #0
  sta $4016
  ldx #8
button:
  lda $4016
  lsr a
  rol pad
  dex
  bne button

  lda pad
  lsr a
  bcc notright
  ldx px
  cpx #238
  bcs notright
  inc px
  inc px
notright:
  lsr a
  bcc notleft
  ldx px
  cpx #4
  bcc notleft
  dec px
  dec px
notleft:
  lsr a
  bcc notdown
  ldx py
  cpx #180
  bcs notdown
  inc py
  inc py
notdown:
  lsr a
  bcc notup
  ldx py
  cpx #52
  bcc notup
  dec py
  dec py
notup:

  lda px         ; caught when the middles are less than 12 apart both ways
  sec
  sbc cx
  clc
  adc #15
  cmp #23
  bcs missed
  lda py
  sec
  sbc cy
  clc
  adc #15
  cmp #23
  bcs missed

  lda #%10000010 ; a square wave that fades
  sta $4000
  lda #%00001000
  sta $4001
  lda #$6A
  sta $4002
  lda #%00001000
  sta $4003
  jsr random
  and #$7F
  clc
  adc #56
  sta cx
  jsr random
  and #$7F
  clc
  adc #56
  sta cy
  inc ones
  lda ones
  cmp #10
  bne missed
  lda #0
  sta ones
  inc tens
  lda tens
  cmp #10
  bne missed
  lda #0
  sta tens
missed:

  lda pad        ; A held: the other colours
  asl a
  lda #0
  rol a
  sta oam+2
  sta oam+6
  sta oam+10
  sta oam+14
  ldx #$30
  stx oam+1
  inx
  stx oam+5
  inx
  stx oam+9
  inx
  stx oam+13
  ldx py
  stx oam
  stx oam+4
  lda py
  clc
  adc #8
  sta oam+8
  sta oam+12
  ldx px
  stx oam+3
  stx oam+11
  lda px
  clc
  adc #8
  sta oam+7
  sta oam+15

  lda cy
  sta oam+16
  lda cx
  sta oam+19
  lda #2
  sta oam+18
  lda frame      ; the coin turns every 16 frames
  lsr a
  lsr a
  lsr a
  lsr a
  and #1
  clc
  adc #$34
  sta oam+17
  jmp main

random:
  lda seed
  asl a
  bcc even
  eor #$1D
even:
  sta seed
  rts

nmi:
  pha
  lda #0
  sta $2003
  lda #>oam
  sta $4014
  lda #$20       ; the score
  sta $2006
  lda #$99
  sta $2006
  lda tens
  sta $2007
  lda ones
  sta $2007
  lda #0
  sta $2005
  sta $2005
  lda #%10000000
  sta $2000
  lda #%00011110
  sta $2001
  inc frame
  pla
irq:
  rti

palette:
  .byte $0F, $30, $30, $30, $0F, $30, $30, $30, $0F, $30, $30, $30, $0F, $30, $30, $30
  .byte $0F, $2A, $1A, $0F, $0F, $24, $14, $0F, $0F, $28, $17, $30, $0F, $30, $30, $30

strings:         ; where on the screen, how long, what
  .byte $20, $85, 4
  .text "KNES"
  .byte $20, $93, 5
  .text "SCORE"
  .byte $23, $08, 15
  .text "CATCH THE COINS"
  .byte $23, $45, 22
  .text "ARROWS MOVE    Z COLOR"
  .byte 0

  .org $FFFA
  .word nmi, reset, irq

; ---- Tiles
  .org $10000
  .include "font.inc"

  .org $10300

; $30: the face, quarter 1
  .byte %00000000, %00000011, %00001111, %00011111, %00111111, %00111111, %01111111, %01111111
  .byte %00000111, %00011100, %00110000, %01100000, %01000000, %11000100, %10000100, %10000100

; $31: the face, quarter 2
  .byte %00000000, %11000000, %11110000, %11111000, %11111100, %11111100, %11111110, %11111110
  .byte %11100000, %00111000, %00001100, %00000110, %00000010, %00100011, %00100001, %00100001

; $32: the face, quarter 3
  .byte %01111111, %01111111, %00111111, %00111111, %00011111, %00001111, %00000011, %00000000
  .byte %10000000, %10000000, %11001000, %01000111, %01100000, %00110000, %00011100, %00000111

; $33: the face, quarter 4
  .byte %11111110, %11111110, %11111100, %11111100, %11111000, %11110000, %11000000, %00000000
  .byte %00000001, %00000001, %00010011, %11100010, %00000110, %00001100, %00111000, %11100000

; $34: the coin
  .byte %00000000, %00111100, %01111110, %01111110, %01111110, %01111110, %00111100, %00000000
  .byte %00111100, %01000010, %10011001, %10010001, %10010001, %10011001, %01000010, %00111100

; $35: the coin, turned
  .byte %00000000, %00011000, %00011000, %00011000, %00011000, %00011000, %00011000, %00000000
  .byte %00011000, %00100100, %00100100, %00100100, %00100100, %00100100, %00100100, %00011000
