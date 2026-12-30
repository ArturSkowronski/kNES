; The console, and what every program here starts with.
PPUCTRL   = $2000
PPUMASK   = $2001
PPUSTATUS = $2002
PPUSCROLL = $2005
PPUADDR   = $2006
PPUDATA   = $2007
OAMDMA    = $4014
JOY1      = $4016

.org $0201                      ; the loader jumps here
        jmp start

; The game's sound engine still works for us, called once a frame.
SoundEngine = $F2D0
OperMode    = $0770             ; it stays quiet while this is zero
AreaMusic   = $FB               ; $01 ground, $02 water, $04 underground, $40 star
EventMusic  = $FC               ; $01 death
Square2Fx   = $FE               ; $01 coin
