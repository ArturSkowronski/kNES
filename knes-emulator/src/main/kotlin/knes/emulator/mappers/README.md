# Why Multiple Mappers are Needed for NES Emulation

## Introduction to NES Memory Mapping

The Nintendo Entertainment System (NES) was released in the mid-1980s with hardware limitations typical of that era. One significant limitation was the addressable memory space of the 6502 CPU used in the NES, which could only directly address 64KB of memory. However, many NES games required more memory than this limit, especially as games became more complex over the console's lifespan.

To overcome this limitation, NES cartridges implemented a technique called "memory mapping" or "bank switching." This technique allowed games to use more memory than the CPU could directly address by dynamically swapping different "banks" of memory into the CPU's addressable space.

## What is a Mapper?

In the context of NES emulation, a "mapper" is a hardware component inside the game cartridge that controls how memory is mapped between the cartridge and the console. Each mapper implements a specific bank-switching scheme, determining how ROM and RAM are accessed by the CPU and PPU (Picture Processing Unit).

The mapper sits between the game's ROM/RAM and the console's CPU/PPU, translating memory accesses and potentially modifying them based on its internal state. This allows games to:

1. Use more program code (PRG-ROM) than the CPU can directly address
2. Use more graphical data (CHR-ROM) than the PPU can directly address
3. Implement special hardware features not natively supported by the NES

## Why Different Games Used Different Mappers

Game developers created different mapper designs to meet various requirements:

1. **Memory Size Requirements**: As games grew larger and more complex, they needed more sophisticated memory management.
2. **Cost Considerations**: Simpler mappers were cheaper to manufacture, so games with modest requirements used simpler mappers.
3. **Special Hardware Features**: Some games needed special features like additional sound channels, IRQ (Interrupt Request) timers, or SRAM (Static RAM) for save data.
4. **Different Manufacturers**: Different companies developed their own mapper designs optimized for their specific needs.

## Examples of Different Mapper Types

1. **Mapper 0 (NROM)**: The simplest mapper with no bank switching, used for small games like Super Mario Bros.
2. **Mapper 1 (MMC1)**: A common mapper that supports PRG-ROM and CHR-ROM banking, used in games like The Legend of Zelda.
3. **Mapper 2 (UNROM)**: A simple mapper that only switches PRG-ROM banks, used in games like Mega Man.
4. **Mapper 4 (MMC3)**: A sophisticated mapper with IRQ capabilities, used in games like Super Mario Bros. 3.
5. **Mapper 5 (MMC5)**: Nintendo's most capable mapper, with banking for up to 1MB of PRG-ROM and of CHR-ROM, extra RAM, a scanline IRQ, a multiplier, extra sound channels, and a hand in the PPU's own fetches: a palette and a bank for every background tile. Used in Castlevania III.
6. **Mapper 7 (AxROM)**: A simple mapper with a single switchable PRG-ROM bank and single-screen mirroring.

Each mapper implementation in the kNES codebase extends the `MapperDefault` class and overrides specific methods to implement its unique memory mapping scheme.

## Mappers kNES Implements

| Mapper | Class | Notes |
|--------|-------|-------|
| 0 (NROM) | `MapperDefault` | Also the base class: RAM, the console's registers, the joypads. |
| 1 (MMC1) | `MapperMMC1` | The serial shift register, PRG/CHR banking, mirroring control. |
| 5 (MMC5) | `MapperMMC5` | Everything but the expansion audio and battery saves; see the class comment for the list. |

A mapper normally only moves banks about. The MMC5 also changes what the PPU fetches and counts its scanlines, so it implements `PpuBusExtension` (in the `ppu` package) as well: the PPU asks it for each background tile and attribute, and tells it when a scanline starts.

## How Mappers are Selected in kNES

In the kNES emulator, the appropriate mapper is selected based on information in the ROM header:

1. When a ROM is loaded, the emulator reads the mapper type from the ROM header (bytes 6 and 7).
2. `MapperProducer.produce()` creates an instance of the appropriate mapper class based on this type. Its `SUPPORTED` set is the one list of mappers with a real implementation; `ROM.mapperSupported` and `NES.isMapperSupported` both answer from it.
3. The mapper is then initialized with the ROM data and connected to the emulated NES system.

If a ROM uses a mapper that isn't supported by the emulator, it is loaded on an NROM substitute, which will not run it correctly. The loader reports an error when that happens, and `NES.isMapperSupported` is false afterwards.

To add a mapper: write the class, add its number to `MapperProducer` (the `when` and `SUPPORTED`), give it a name in `ROM.mapperName`, and test it the way `MapperMMC1Test` and `MapperMMC5Test` do.

## Why Emulators Need Multiple Mapper Implementations

An knes.emulator.NES emulator needs to implement multiple mappers for several reasons:

1. **Game Compatibility**: To support a wide range of NES games, an emulator must implement all the mapper types used by those games.
2. **Accurate Emulation**: Different mappers behave differently, and accurate emulation requires implementing these differences.
3. **Special Features**: Some games rely on special mapper features for gameplay mechanics, sound, or graphics.

Without the correct mapper implementation, a game might:
- Fail to load
- Display corrupted graphics
- Have incorrect behavior
- Crash at certain points

## Conclusion

The need for multiple mappers in NES emulation stems from the hardware diversity of original NES cartridges. Game developers created various mapper designs to overcome the memory limitations of the NES and implement special features. To accurately emulate these games, an emulator must implement all these different mapper types.

The kNES emulator implements three of them so far — NROM, MMC1 and MMC5 — which between them span the range, from the simplest cartridge there is to the most elaborate chip Nintendo made. The mappers in between, MMC3 above all, are still to be written.

Understanding the role of mappers is crucial for NES emulation, as they represent a significant part of what made each NES game unique from a hardware perspective.