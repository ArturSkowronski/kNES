// What a byte says when the processor runs it. For people to read: the console itself is
// knes.js, and the test compares this table with the one it goes by.

/** By opcode, sixteen a line: the name, and a letter for where its operand is. */
const TABLE = `
  BRK ORAp STP SLOp NOPz ORAz ASLz SLOz PHP ORA# ASLa ANC# NOPw ORAw ASLw SLOw
  BPLr ORAq STP SLOq NOPx ORAx ASLx SLOx CLC ORAY NOP SLOY NOPX ORAX ASLX SLOX
  JSRw ANDp STP RLAp BITz ANDz ROLz RLAz PLP AND# ROLa ANC# BITw ANDw ROLw RLAw
  BMIr ANDq STP RLAq NOPx ANDx ROLx RLAx SEC ANDY NOP RLAY NOPX ANDX ROLX RLAX
  RTI EORp STP SREp NOPz EORz LSRz SREz PHA EOR# LSRa ALR# JMPw EORw LSRw SREw
  BVCr EORq STP SREq NOPx EORx LSRx SREx CLI EORY NOP SREY NOPX EORX LSRX SREX
  RTS ADCp STP RRAp NOPz ADCz RORz RRAz PLA ADC# RORa ARR# JMPi ADCw RORw RRAw
  BVSr ADCq STP RRAq NOPx ADCx RORx RRAx SEI ADCY NOP RRAY NOPX ADCX RORX RRAX
  NOP# STAp NOP# SAXp STYz STAz STXz SAXz DEY NOP# TXA XAA# STYw STAw STXw SAXw
  BCCr STAq STP SHAq STYx STAx STXy SAXy TYA STAY TXS TASY SHYX STAX SHXY SHAY
  LDY# LDAp LDX# LAXp LDYz LDAz LDXz LAXz TAY LDA# TAX LXA# LDYw LDAw LDXw LAXw
  BCSr LDAq STP LAXq LDYx LDAx LDXy LAXy CLV LDAY TSX LASY LDYX LDAX LDXY LAXY
  CPY# CMPp NOP# DCPp CPYz CMPz DECz DCPz INY CMP# DEX AXS# CPYw CMPw DECw DCPw
  BNEr CMPq STP DCPq NOPx CMPx DECx DCPx CLD CMPY NOP DCPY NOPX CMPX DECX DCPX
  CPX# SBCp NOP# ISCp CPXz SBCz INCz ISCz INX SBC# NOP SBC# CPXw SBCw INCw ISCw
  BEQr SBCq STP ISCq NOPx SBCx INCx ISCx SED SBCY NOP ISCY NOPX SBCX INCX ISCX`.trim().split(/\s+/)

// How each letter is written, and how many bytes the whole instruction takes.
const MODES = {
  '': [1, () => ''],
  a: [1, () => 'A'],
  '#': [2, (v) => '#' + hex(v)],
  z: [2, (v) => hex(v)],
  x: [2, (v) => hex(v) + ',X'],
  y: [2, (v) => hex(v) + ',Y'],
  w: [3, (v) => hex(v, 4)],
  X: [3, (v) => hex(v, 4) + ',X'],
  Y: [3, (v) => hex(v, 4) + ',Y'],
  i: [3, (v) => `(${hex(v, 4)})`],
  p: [2, (v) => `(${hex(v)},X)`],
  q: [2, (v) => `(${hex(v)}),Y`],
  r: [2, (v) => (v < 128 ? '+' : '-') + (v < 128 ? v : 256 - v)],
}

// In plain words. `it` is what the instruction works on.
const WORDS = {
  LDA: (it) => `Copy ${it} into register A.`,
  LDX: (it) => `Copy ${it} into register X.`,
  LDY: (it) => `Copy ${it} into register Y.`,
  STA: (it) => `Write register A into ${it}.`,
  STX: (it) => `Write register X into ${it}.`,
  STY: (it) => `Write register Y into ${it}.`,
  INC: (it) => `Add one to ${it}.`,
  DEC: (it) => `Subtract one from ${it}.`,
  ASL: (it) => `Double ${it}.`,
  LSR: (it) => `Halve ${it}.`,
  ROL: (it) => `Double ${it} and add the carry.`,
  ROR: (it) => `Halve ${it} and add the carry.`,
  ADC: (it) => `Add ${it} to register A.`,
  SBC: (it) => `Subtract ${it} from register A.`,
  AND: (it) => `Keep the bits of register A that are also in ${it}.`,
  ORA: (it) => `Add the bits of ${it} to register A.`,
  EOR: (it) => `Flip the bits of register A that are in ${it}.`,
  CMP: (it) => `Compare register A with ${it}. Nothing else changes.`,
  CPX: (it) => `Compare register X with ${it}. Nothing else changes.`,
  CPY: (it) => `Compare register Y with ${it}. Nothing else changes.`,
  BIT: (it) => `Test the bits of ${it}. Nothing else changes.`,
  SLO: (it) => `Double ${it}. Also change register A.`,
  NOP: () => 'Do nothing.',
  PHA: () => 'Put register A on the stack.',
  PLA: () => 'Take register A from the stack.',
  PHP: () => 'Put the processor flags on the stack.',
  PLP: () => 'Take one byte from the stack. Use it as the processor flags.',
  RTS: () => 'Return to the code that called this one.',
  RTI: () => 'Take the processor flags and an address from the stack. Continue at this address.',
  BRK: () => 'Stop this code and run the interrupt routine.',
  STP: () => 'Stop the processor until Reset.',
  INX: () => 'Add one to register X.',
  INY: () => 'Add one to register Y.',
  DEX: () => 'Subtract one from register X.',
  DEY: () => 'Subtract one from register Y.',
}
const BRANCHES = {
  BPL: 'the last result was not negative', BMI: 'the last result was negative', BVC: 'nothing overflowed', BVS: 'something overflowed',
  BCC: 'there is no carry', BCS: 'there is a carry', BNE: 'the last result was not zero', BEQ: 'the last result was zero',
}

export const hex = (value, digits = 2) => '$' + value.toString(16).toUpperCase().padStart(digits, '0')

/** The names in the table, for the test. */
export const instructionAt = (opcode) => TABLE[opcode].slice(0, 3)
export const lengthOf = (opcode) => MODES[TABLE[opcode].slice(3)][0]

/** The instruction that `bytes` start with: its `code`, what it does in `words`, and its `length`. */
export function read(bytes) {
  const name = instructionAt(bytes[0])
  const mode = TABLE[bytes[0]].slice(3)
  const [length, write] = MODES[mode]
  const operand = length === 3 ? bytes[1] | bytes[2] << 8 : length === 2 ? bytes[1] : 0
  return { length, operand, code: `${name} ${write(operand)}`.trim(), words: explain(name, mode, operand) }
}

function explain(name, mode, operand) {
  const address = hex(operand, 4)
  if (name === 'JMP') return mode === 'i' ? `Read an address at ${address}. Continue there.` : `Continue at ${address}.`
  if (name === 'JSR') return `Run the code at ${address}. Then return.`
  if (BRANCHES[name]) {
    return `Go ${operand < 128 ? `${operand} bytes forward` : `${256 - operand} bytes back`} if ${BRANCHES[name]}.`
  }
  const it = mode === 'a' ? 'register A' : mode === '#' ? `the number ${operand}`
    : 'pq'.includes(mode) && mode ? `the byte that ${address} points to`
      : /[xyXY]/.test(mode) ? `the byte at ${address} plus register ${mode.toUpperCase()}` : `the byte at ${address}`
  if (WORDS[name]) return WORDS[name](it)
  if (/^T[AXYS][AXYS]$/.test(name)) return `Copy register ${name[1]} into ${name[2]}.`
  if (/^(CL|SE)[CDIV]$/.test(name)) return `${name[0] === 'C' ? 'Clear' : 'Set'} a processor flag.`
  return 'An instruction without documentation. It does two operations.'
}
