# Three bricks and a new game

*Title for Hacker News: **Show HN: Turn Super Mario Bros. into any game, with button presses***

On 25 December, Mikola Lysenko released a run that finishes Super Mario Bros. in 56.8 seconds. Mario enters World 1-2, breaks three bricks, and the ending starts. The game is not changed. It gets only button presses.

I wanted to know what else you can do with the same bug. So I made a page where you say what you want to play. Claude writes the game, and the original Super Mario Bros. runs it:

**https://mario-ace-webmcp.fly.dev**

## What happens

The game keeps a list of changes for the screen. The list has space for 63 bytes, and the game does not check this limit. When Mario breaks the first brick, the list grows to 86 bytes. The extra bytes go over other data. One of them is a number that tells the game which brick to use next.

That number is now wrong. The game writes the data for the third brick in the wrong place, over Mario's state. The state becomes 40 (hexadecimal). No such state exists, but the game looks it up in a table and jumps to the address that it finds there.

The address points to three sound counters. In that frame, they contain 20 17 19. For the processor, this is an instruction: go to $1917. The five bytes there are the positions of the score numbers on the screen. Mario hit the enemies in exact places, so these bytes are also instructions. They change one number in the game from 3 to 6.

After that, the game runs the buttons of the two controllers as code. It runs one instruction in each frame.

## What I added

Lysenko's run uses the buttons to start the ending. I replaced this part with a program of 13 bytes. It reads a larger program from the controllers, up to 1,536 bytes, and starts it.

You connect Claude Code on your computer to the page through WebMCP. You write one sentence, for example "rocks fall from the sky and Mario must not touch them". Claude writes the program, runs it, looks at the memory, and corrects its errors. Then you press Play. The page shows one real session: Claude made Mario build a logo from blocks in 3 minutes and 41 seconds.

The menu has Snake, Pong, Minesweeper and World -1. It also has Mario-GPT, a small language model by logitsml. You can also write a program yourself in 6502 assembly.

## Try it

You need your own, legally obtained ROM of Super Mario Bros. The file stays in your browser. When you open it, the page shows the instruction for Claude.

No ROM? I made a small game with the same type of bug. It asks for your name and has space for 8 letters. Type `6H6H6H6HA`, and one hero becomes 16. You do this by hand, and it is real code execution.

[The page about the exploit](https://mario-ace-webmcp.fly.dev/exploit.html) shows each step. You do not need to know assembly.

## Who did the hard part

Other people did. The TASVideos community studied this game for years. In May 2023, GTAce99 used the same list to crash the game. Kan18 documented the first step separately. Lysenko put the full route together and [wrote about it](https://0fps.net/2026/12/30/finding-code-execution-in-world-1-2-of-super-mario-bros/). The article says that it is not known who was first.

It also says that the run "has enabled a bunch of weird people to vibe code tacky ACE demos that I take no responsibility for". This is one of them.

The code is open source: [kNES](https://github.com/ArturSkowronski/kNES), an NES emulator in Kotlin. This is a fan project. Nintendo has no part in it.

---

# Trzy cegły i nowa gra

25 grudnia ukazało się przejście Super Mario Bros. w 56,8 sekundy, praca osoby podpisanej Mikola Lysenko. Mario wchodzi do świata 1-2, rozbija trzy cegły i zaczyna się zakończenie. Nikt nie zmienił gry. Dostaje ona tylko wciśnięcia przycisków.

Chciałem sprawdzić, co jeszcze da się zrobić z tym samym błędem. Tak powstała strona, na której mówisz, w co chcesz zagrać. Claude pisze grę, a oryginalne Super Mario Bros. ją uruchamia:

**https://mario-ace-webmcp.fly.dev**

## Co się dzieje

Gra trzyma w pamięci listę zmian do narysowania na ekranie. Mieszczą się na niej 63 bajty, ale gra nie pilnuje tego limitu. Po rozbiciu pierwszej cegły lista ma 86 bajtów i nadpisuje sąsiednie dane, w tym numer, po którym gra wybiera miejsce na dane następnej cegły.

Numer jest teraz błędny, więc dane trzeciej cegły trafiają tam, gdzie gra zapisuje stan Maria. Stan przyjmuje wartość 40 (szesnastkowo). Takiego stanu nie ma, ale gra i tak szuka go w tabeli i skacze pod adres, który tam znajdzie.

Pod tym adresem leżą trzy liczniki dźwięków. W tej jednej klatce mają wartości 20 17 19, a dla procesora to instrukcja: idź do $1917. Tam jest pięć bajtów z pozycjami punktów na ekranie. Mario trafił wrogów w dokładnie wybranych miejscach, więc te bajty też są instrukcjami. Zmieniają w grze jedną liczbę z 3 na 6.

Od tej chwili gra wykonuje przyciski obu kontrolerów jako kod, po jednej instrukcji na klatkę.

## Co dodałem

W przejściu Lysenko przyciski uruchamiają zakończenie gry. Ja wstawiłem w to miejsce program o długości 13 bajtów. Wczytuje on z kontrolerów większy program, do 1536 bajtów, i go uruchamia.

Claude Code z Twojego komputera łączy się ze stroną przez WebMCP. Wystarczy jedno zdanie, na przykład „z nieba spadają kamienie, a Mario nie może ich dotknąć”. Claude pisze program, uruchamia go, sprawdza pamięć i poprawia błędy. Potem wciskasz Play. Na stronie jest zapis prawdziwej sesji: w 3 minuty i 41 sekund Claude zrobił program, w którym Mario układa logo z bloków.

W menu są Snake, Pong, Saper i świat -1, a także Mario-GPT, mały model językowy autorstwa logitsml. Program można też napisać samodzielnie, w asemblerze 6502.

## Jak spróbować

Potrzebujesz własnego, legalnie zdobytego ROM-u Super Mario Bros. Plik nie opuszcza przeglądarki. Gdy go otworzysz, strona pokaże instrukcję dla Claude'a.

Nie masz ROM-u? Zrobiłem małą grę z błędem tego samego rodzaju. Pyta o imię i ma miejsce na 8 liter. Wpisz `6H6H6H6HA`, a z jednego bohatera zrobi się szesnastu. Robisz to ręcznie i jest to prawdziwe wykonanie kodu.

[Strona o exploicie](https://mario-ace-webmcp.fly.dev/exploit.html) pokazuje każdy krok. Znajomość asemblera nie jest potrzebna.

## Kto wykonał najtrudniejszą część

Inni. Społeczność TASVideos badała tę grę latami. W maju 2023 ta sama lista posłużyła GTAce99 do zawieszenia gry. Niezależny opis pierwszego kroku pochodzi od Kan18. Cała trasa i [jej opis](https://0fps.net/2026/12/30/finding-code-execution-in-world-1-2-of-super-mario-bros/) to praca Lysenko, a w opisie jest zastrzeżenie, że nie wiadomo, kto był pierwszy.

Jest tam też zdanie, że to przejście „pozwoliło gromadzie dziwnych ludzi vibe-code'ować tandetne dema ACE, za które nie biorę odpowiedzialności". To jedno z nich.

Kod jest otwarty: [kNES](https://github.com/ArturSkowronski/kNES), emulator NES-a w Kotlinie. To projekt fanowski. Nintendo nie ma z nim nic wspólnego.
