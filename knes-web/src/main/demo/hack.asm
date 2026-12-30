; A game to break by hand: it asks for a name, has space for eight letters and does not check.
;
; The ninth letter goes over the number of a greeting. The game looks the number up in a table
; without a check and jumps to what it finds there, which is the name. So the name runs as
; code: these are the mistakes of the route through World 1-2, without its exact frames.
; What makes it kind to beginners: a letter is a number below $24, the letter 6 is ASL, "double
; the byte at", and the numbers worth doubling are at the letters they begin with.
;
; Ours from the first byte to the last tile, so the site may give it away. Assembled into
; webapp/roms/hack.nes; DemoRomTest says how. hack.js knows the addresses that are marked "page".

temp = $00
low = $01
high = $02
row = $03
number = $04
spot = $05     ; two bytes

gold = $10     ; G  page
heroes = $11   ; H  page
jump = $13     ; J  page
speed = $1C    ; S  page

mode = $25     ; page: 0 asks for the name, 1 plays
pick = $26     ; page: the letter to add next
length = $27   ; page
pad = $28      ; A B Select Start Up Down Left Right, from bit 7 to bit 0
old = $29
fresh = $2A
frame = $2B
hello = $2C    ; which greeting to show
celllow = $2D  ; a tile for the NMI to change, if cellnew
celltile = $2E
cellnew = $2F
many = $30     ; heroes on the screen, 16 at the most
index = $31
floor = $32
herox = $33
heroy = $34    ; page: 128 once it listens to the letters, 0 while it draws
step = $35
back = $36     ; $40 when they walk to the left
oamat = $37
force = $38    ; jump, but no more than fits

oam = $0200
name = $0300   ; page: eight letters...
greeting = $0308 ; page: ...and what is after them
ground = $0309 ; page: how high the ground is, for each of the 32 columns. 96 is also RTS
hx = $0400
hy = $0410
hv = $0420     ; down is positive
hp = $0430     ; when to jump next

; ---- iNES header: one 16 KB program bank, one 8 KB tile bank, mapper 0
  .org $BFF0
  .byte $4E, $45, $53, $1A, 1, 1, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0

  .org $C000
reset:
  sei
  cld
  ldx #$40
  stx $4017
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
  sta $0400,x
  inx
  bne clear
warm2:
  bit $2002
  bpl warm2
  lda #%00000011
  sta $4015

; ---- A new name
again:
  jsr dark
  lda #0
  sta mode
  sta length
  sta heroy
  sta cellnew
  sta back
  lda #$0A       ; A
  sta pick
  lda #1
  sta heroes
  sta speed
  lda #5
  sta gold
  lda #3
  sta jump
  lda #$FF
  sta hello
  ldx #0
  lda #0
wipe:
  sta name,x
  inx
  cpx #8
  bne wipe
  lda frame      ; one of the four greetings
  and #3
  sta greeting
  ldx #0
  lda #96
flat:
  sta ground,x
  inx
  cpx #$F0
  bne flat
  jsr landscape
  ldx #asks-strings
  jsr write
  jsr boxes
  jsr light

naming:
  jsr wait
  jsr hide
  lda #216       ; the hero waits
  sta herox
  lda #128
  sta heroy
  lda #0
  sta oamat
  lda frame
  and #$20
  lsr a
  lsr a
  lsr a
  sta step
  jsr hero
  jsr cursor

  lda fresh
  lsr a
  bcc notright
  lda #6
  bne turn
notright:
  lsr a
  bcc notleft
  lda #30
  bne turn
notleft:
  lsr a
  bcc notdown
  lda #35
  bne turn
notdown:
  lsr a
  bcc notup
  lda #1
turn:
  clc
  adc pick
  cmp #36
  bcc turned
  sbc #36
turned:
  sta pick
  jsr tick
  jmp naming
notup:
  lsr a
  bcc notstart
  jmp greet
notstart:
  lsr a          ; Select
  lsr a
  bcc notb
  ldx length
  beq naming
  dex
  stx length
  lda #$24
  jsr cell
  ldx length
  lda #96        ; put back what was there
  cpx #9
  bcs putback
  lda #0
putback:
  sta name,x
  jsr tick
  jmp naming
notb:
  lsr a
  bcc naming
  lda pick
  jsr cell
  ldx length
  lda pick
  sta name,x     ; and here should be: is X less than 8?
  inc length
  jsr blip
  jmp naming

; ---- Say hello: here the number is looked up
greet:
  lda greeting
  asl a
  tax
  lda greetings,x
  sta spot
  lda greetings+1,x
  sta spot+1
  jsr there
  jmp play
there:
  jmp (spot)

greetings:       ; for the numbers 0 to 3...
  .word hello0, hello1, hello2, hello3
texts:           ; ...and then other things, which are the addresses of texts
  .word name, name, name, name, name, name, name, name
  .word name, name, name, name, name, name, name, name
  .word name, name, name, name, name, name, name, name
  .word name, name, name, name, name, name, name, name

hello0:
  lda #0
  sta hello
  rts
hello1:
  lda #1
  sta hello
  rts
hello2:
  lda #2
  sta hello
  rts
hello3:
  lda #3
  sta hello
  rts

; ---- The game itself: heroes who walk and jump
play:
  jsr dark
  lda #1
  sta mode
  lda heroes
  cmp #17
  bcc fits
  lda #16
fits:
  sta many
  lda jump
  cmp #100
  bcc jumps
  lda #100
jumps:
  sta force
  ldx #0
place:
  txa
  and #3
  tay
  lda columns,y
  sta temp
  txa
  and #$0C
  asl a
  asl a
  adc temp
  sta hx,x
  lda #16
  sta hy,x
  lda #0
  sta hv,x
  txa
  asl a
  asl a
  asl a
  sta temp
  txa
  adc temp
  adc temp
  sta hp,x
  inx
  cpx #16
  bne place
  jsr landscape
  jsr floors
  ldx #plays-strings
  jsr write
  ldx hello
  bmi nohello
  lda hellos,x
  tax
  jsr write
nohello:
  jsr thename
  jsr fanfare
  jsr light

playing:
  jsr wait
  jsr hide
  lda fresh
  and #$10
  beq goon
  jmp again
goon:
  lda pad
  lsr a
  bcc notforth
  ldx #0
  stx back
notforth:
  lsr a
  bcc notback
  ldx #$40
  stx back
notback:
  lda #0
  sta oamat
  sta index
  lda fresh
  bpl everyhero
  jsr hop
everyhero:
  ldx index
  cpx many
  bcs playing
  jsr move
  jsr hero
  inc index
  bne everyhero

move:            ; hero X, into herox, heroy and step
  lda back
  bne west
  lda hx,x
  clc
  adc speed
  jmp went
west:
  lda hx,x
  sec
  sbc speed
went:
  sta hx,x
  sta herox

  txa            ; how high the floor is here
  lsr a
  lsr a
  tay
  lda tops,y
  sta floor
  cpy #0
  bne above
  lda herox
  clc
  adc #8
  lsr a
  lsr a
  lsr a
  tay
  lda #224
  sec
  sbc ground,y
  sta floor
above:

  lda frame
  and #3
  bne nopull
  lda hv,x
  bmi pull
  cmp #4
  bcs nopull
pull:
  inc hv,x
nopull:
  lda hv,x
  bmi rising
  clc
  adc hy,x
  cmp floor
  bcc moved
  lda #0
  sta hv,x
  inc hp,x       ; stands, and jumps by himself now and then
  lda hp,x
  and #$7F
  bne stands
  lda #0
  sec
  sbc force
  sta hv,x
stands:
  lda floor
  jmp moved
rising:
  clc
  adc hy,x
  bcs moved      ; still on the screen
  lda #0
moved:
  sta hy,x
  sta heroy
  lda hx,x
  and #$10
  lsr a
  lsr a
  sta step
  rts

hop:             ; everybody who stands
  ldx #15
hops:
  lda hv,x
  bne inair
  lda #0
  sec
  sbc force
  sta hv,x
inair:
  dex
  bpl hops
  lda #%10011000
  sta $4000
  lda #%10001011
  sta $4001
  lda #$E0
  sta $4002
  lda #$08
  sta $4003
  rts

hero:            ; at herox and heroy, from sprite oamat, tiles $30 or $34 and on
  ldy oamat
  lda heroy
  sec
  sbc #1
  sta oam,y
  sta oam+4,y
  clc
  adc #8
  sta oam+8,y
  sta oam+12,y
  lda step
  clc
  adc #$30
  sta oam+1,y
  adc #1
  sta oam+5,y
  adc #1
  sta oam+9,y
  adc #1
  sta oam+13,y
  lda #0
  sta oam+2,y
  sta oam+6,y
  sta oam+10,y
  sta oam+14,y
  lda herox
  sta oam+3,y
  sta oam+11,y
  clc
  adc #8
  sta oam+7,y
  sta oam+15,y
  bcc onscreen
  lda #$FF       ; do not come in on the other side by half
  sta oam+4,y
  sta oam+12,y
onscreen:
  tya
  clc
  adc #16
  sta oamat
  rts

; ---- Letters of the name
where:           ; the place of letter X: celllow, all of them are at $21xx. Carry if there is none
  txa
  ldy #0
lines:
  cmp #12
  bcc inline
  sbc #12
  iny
  cpy #4
  bne lines
  sec
  rts
inline:
  sta temp
  asl a
  adc rows,y
  sta celllow
  clc
  rts

cell:            ; tile A at letter `length`
  sta celltile
  ldx length
  jsr where
  bcs nocell
  inc cellnew
nocell:
  rts

cursor:          ; the letter to add, where it will go
  ldx length
  jsr where
  bcs nocell
  tya
  asl a
  asl a
  asl a
  asl a
  adc #71
  sta oam+20
  sbc #7
  sta oam+16
  clc
  adc #16
  sta oam+24
  lda temp
  asl a
  asl a
  asl a
  asl a
  adc #48
  sta oam+19
  sta oam+23
  sta oam+27
  lda #1
  sta oam+18
  sta oam+22
  sta oam+26
  lda pick
  sta oam+21
  lda frame
  and #$10
  beq arrows
  lda #$FF
  sta oam+16
  sta oam+24
arrows:
  lda #$29
  sta oam+17
  lda #$2A
  sta oam+25
  rts

; ---- Everything that is drawn while the screen is off
landscape:
  lda #$3F
  sta $2006
  lda #0
  sta $2006
  tax
colors:
  lda palette,x
  sta $2007
  inx
  cpx #32
  bne colors

  lda #$20
  sta $2006
  lda #0
  sta $2006
  sta row
rowloop:
  ldx #0
colloop:
  lda ground,x   ; the first row of ground here is 30 less an eighth of it
  lsr a
  lsr a
  lsr a
  sta temp
  lda #30
  sec
  sbc temp
  sta temp
  lda row
  sec
  sbc temp       ; how deep this is
  bcc air
  cmp #2
  bcs air
  adc #$2B
  bne tile
air:
  lda #$24
tile:
  sta $2007
  inx
  cpx #32
  bne colloop
  inc row
  lda row
  cmp #30
  bne rowloop

  ldx #64        ; colours: the sky, and from row 18 on the ground
attributes:
  lda #0
  cpx #33
  bcs attribute
  lda #$50
  cpx #25
  bcs attribute
  lda #$55
attribute:
  sta $2007
  dex
  bne attributes

  ldx #always-strings
  jsr write
  lda #$2B
  ldx heroes
  jsr three
  lda #$3B
  ldx speed
  jsr three
  lda #$6B
  ldx gold
  jsr three
  lda #$7B
  ldx jump
  jmp three

write:           ; the texts from strings+X on: where, how long, what
  lda strings,x
  beq written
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
  beq write
written:
  rts

three:           ; the number X as three digits at $20AA
  ldy #$20
  sty $2006
  sta $2006
  txa
  ldy #0
hundreds:
  cmp #100
  bcc tens
  sbc #100
  iny
  bne hundreds
tens:
  sty $2007
  ldy #0
tensloop:
  cmp #10
  bcc ones
  sbc #10
  iny
  bne tensloop
ones:
  sty $2007
  sta $2007
  rts

boxes:           ; under the eight letters there is space for
  lda #$21
  sta $2006
  lda #$46
  sta $2006
  ldx #8
box:
  lda #$28
  sta $2007
  lda #$24
  sta $2007
  dex
  bne box
  rts

floors:          ; one for every four heroes above the first
  ldy #1
nextfloor:
  tya
  asl a
  asl a
  cmp many
  bcs nomore
  lda floorhigh,y
  sta $2006
  lda floorlow,y
  sta $2006
  ldx #32
  lda #$2D
plank:
  sta $2007
  dex
  bne plank
  iny
  cpy #4
  bne nextfloor
nomore:
  rts

thename:         ; as much of it as fits into a line
  lda #$22
  sta $2006
  lda #$E8
  sta $2006
  ldx #0
nameletter:
  cpx length
  beq named
  cpx #22
  beq named
  lda name,x
  sta $2007
  inx
  bne nameletter
named:
  rts

; ---- The screen, the pad and the noises
dark:
  lda #0
  sta $2000
  sta $2001
  rts

light:
  bit $2002
lights:
  bit $2002
  bpl lights
  lda #0
  sta cellnew
  lda #%10000000
  sta $2000
  rts

hide:
  lda #$FF
  ldx #0
hiding:
  sta oam,x
  inx
  inx
  inx
  inx
  bne hiding
  rts

wait:            ; for the next frame, and then the pad
  lda frame
waits:
  cmp frame
  beq waits
  lda pad
  sta old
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
  lda old
  eor #$FF
  and pad
  sta fresh
  rts

tick:
  lda #%10010011
  ldx #$50
  bne sound
blip:
  lda #%10011000
  ldx #$8E
sound:
  sta $4000
  lda #%00001000
  sta $4001
  stx $4002
  sta $4003
  rts

fanfare:
  lda #%10011010
  sta $4000
  sta $4004
  lda #%10111010 ; up, in steps
  sta $4001
  lda #%00001000
  sta $4005
  lda #$FE
  sta $4002
  lda #$A9
  sta $4006
  lda #%00001001
  sta $4003
  sta $4007
  rts

nmi:
  pha
  lda #0
  sta $2003
  lda #>oam
  sta $4014
  lda cellnew
  beq nocellnow
  lda #$21
  sta $2006
  lda celllow
  sta $2006
  lda celltile
  sta $2007
  lda #0
  sta cellnew
nocellnow:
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

rows:            ; the lines of the name: 9, 11, 13 and 15
  .byte $26, $66, $A6, $E6
columns:
  .byte 24, 88, 152, 216
tops:            ; where a hero stands on each floor
  .byte 0, 96, 64, 32
floorhigh:
  .byte 0, $21, $21, $20
floorlow:
  .byte 0, $C0, $40, $C0

palette:
  .byte $0F, $30, $1C, $30, $0F, $30, $2A, $17, $0F, $28, $28, $28, $0F, $30, $30, $30
  .byte $0F, $28, $0F, $30, $0F, $28, $28, $28, $0F, $30, $30, $30, $0F, $30, $30, $30

strings:         ; where on the screen, how long, what
always:
  .byte $20, $22, 8
  .text "H HEROES"
  .byte $20, $32, 7
  .text "S SPEED"
  .byte $20, $62, 6
  .text "G GOLD"
  .byte $20, $72, 6
  .text "J JUMP"
  .byte 0
asks:
  .byte $20, $C6, 17
  .text "WHAT IS YOUR NAME"
  .byte $22, $E6, 21
  .text "UP DOWN  PICK  A  ADD"
  .byte $23, $26, 22
  .text "B  DELETE  START  PLAY"
  .byte 0
plays:
  .byte $23, $46, 21
  .text "A JUMP START NEW NAME"
  .byte 0
greets0:
  .byte $22, $E2, 5
  .text "HELLO"
  .byte 0
greets1:
  .byte $22, $E5, 2
  .text "HI"
  .byte 0
greets2:
  .byte $22, $E5, 2
  .text "YO"
  .byte 0
greets3:
  .byte $22, $E3, 4
  .text "AHOY"
  .byte 0
hellos:
  .byte greets0-strings, greets1-strings, greets2-strings, greets3-strings

  .org $FFFA
  .word nmi, reset, irq

; ---- Tiles
  .org $10000
  .include "font.inc"

  .org $10280

; $28: a place for a letter
  .byte %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %11111111, %11111111
  .byte %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %00000000

; $29: up
  .byte %00011000, %00111100, %01111110, %11111111, %00000000, %00000000, %00000000, %00000000
  .byte %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %00000000

; $2A: down
  .byte %00000000, %00000000, %00000000, %00000000, %11111111, %01111110, %00111100, %00011000
  .byte %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %00000000

; $2B: grass
  .byte %00000000, %00000000, %00000000, %01001000, %11111111, %11111111, %11111011, %11111111
  .byte %11111111, %11111111, %10111011, %01101101, %11111111, %11111111, %11111011, %11111111

; $2C: earth
  .byte %11111111, %11101111, %11111111, %11111110, %10111111, %11111111, %00000100, %00000000
  .byte %11111111, %11101111, %11111111, %11111110, %10111111, %11111111, %00000100, %00000000

; $2D: a floor in the air
  .byte %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %00000000
  .byte %01111110, %11111111, %11111111, %01011010, %00000000, %00000000, %00000000, %00000000

  .org $10300

; $30: the hero stands, quarter 1
  .byte %00000001, %00000011, %00000111, %00001111, %00011111, %00111111, %01111111, %01111101
  .byte %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %00000110, %00000110

; $31: the hero stands, quarter 2
  .byte %10000000, %11000000, %11100000, %11110000, %11111000, %11111100, %11111110, %11011110
  .byte %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %01100000, %01100000

; $32: the hero stands, quarter 3
  .byte %11111101, %11111111, %11111100, %01111111, %00111001, %00000011, %00000110, %00001110
  .byte %00000110, %00000000, %00000011, %00000000, %00000000, %00000000, %00000110, %00001110

; $33: the hero stands, quarter 4
  .byte %11011111, %11111111, %00111111, %11111110, %10011100, %11000000, %01100000, %01110000
  .byte %01100000, %00000000, %11000000, %00000000, %00000000, %00000000, %01100000, %01110000

; $34: he walks, quarter 1
  .byte %00000001, %00000011, %00000111, %00001111, %00011111, %00111111, %01111111, %01111101
  .byte %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %00000110, %00000110

; $35: he walks, quarter 2
  .byte %10000000, %11000000, %11100000, %11110000, %11111000, %11111100, %11111110, %11011110
  .byte %00000000, %00000000, %00000000, %00000000, %00000000, %00000000, %01100000, %01100000

; $36: he walks, quarter 3
  .byte %11111101, %11111111, %11111100, %01111111, %00111001, %00000011, %00001100, %00011100
  .byte %00000110, %00000000, %00000011, %00000000, %00000000, %00000000, %00001100, %00011100

; $37: he walks, quarter 4
  .byte %11011111, %11111111, %00111111, %11111110, %10011100, %11000000, %00110000, %00111000
  .byte %01100000, %00000000, %11000000, %00000000, %00000000, %00000000, %00110000, %00111000
