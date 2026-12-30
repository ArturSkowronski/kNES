# The assembler

One instruction or directive to a line. A comment begins with `;`. Case matters in names, not in instructions.

- **Instructions**: all 56 official ones of the 6502, in the usual notation: `lda #$10`, `lda $10`, `sta $0300,x`,
  `lda ($10),y`, `lda ($10,x)`, `asl a`, `jmp ($0010)`. Addresses below `$100` get the short form by themselves,
  if the name is known by then: define zero page variables before you use them.
- **Names**: `score = $15`, `LAST = 7`, `loop:` alone or in front of an instruction. Letters, digits and `_`. A name can
  be defined once. There are no local labels.
- **Values**: `$FF`, `%1010`, `12`, a name, `*` for the address of the line. `+` and `-` between them, nothing else: no
  `*`, `/`, brackets or `'A'`. `<name` and `>name` are its low and high byte, `<table+3` the low byte of the sum.
- `.byte 1,$2,name,<label` and `.word label,$1234`. A negative number is fine in `.byte`: `.byte -1`.
- `.text "HELLO"`: the tiles of the game's letters. `A-Z 0-9 - * ! .` and space; the rest turns into spaces. `*` is the small ×.
- `.org $0700`: go on there. What nobody writes stays zero.
- `.include "kit.inc"`: one of `console.inc`, `screen.inc`, `kit.inc`, `game.inc`, `enemies.inc`.
- `.reserve $0500,64`: 64 bytes there that the program itself writes to. No code can come there by mistake.
- `.phase $0160` ... `.dephase`: code that is moved there before it runs. `game.inc` begins one for you.

There are no macros, no `.if`, no `.res` or `.ds` (use `.reserve`, or `.org *+16`), no `.db` or `.dw`, no undocumented instructions.

## Often needed

```
        ; if a < b                      ; if a >= b
        lda a                           lda a
        cmp b                           cmp b
        bcs no                          bcc no

        ; 16 bits: a place with a fraction, for slow or smooth movement
        lda xlow
        clc
        adc speedlow
        sta xlow
        lda xhigh
        adc speedhigh
        sta xhigh

        ; every fourth frame                    ; the opposite direction
        lda frame                               sec
        and #3                                  lda #0
        bne skip                                sbc speed
                                                sta speed

        ; a jump table: A is which              ; a routine far away on a condition
        asl a                                   bne near
        tax                                     jmp far
        lda places,x                    near:
        sta $B0
        lda places+1,x
        sta $B1
        jmp ($00B0)
places: .word one,two,three
```
