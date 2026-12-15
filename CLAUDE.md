# Marsan Chess

App de ajedrez para Android (Kotlin, Views + ViewBinding, sin Compose). Se juega
contra Stockfish (con respaldo de un motor propio), en modo 2 jugadores en el mismo
teléfono, con reloj, grabación y replay de partidas, y análisis de cada jugada con
comentarios en español e inglés. 21 paletas de color, 3 estilos de pieza.

Idioma del proyecto: **español** (comentarios, commits y conversación).

## Compilar y probar

No hay emulador configurado; la verificación es compilar + tests + Lint, y la prueba
visual la hace el usuario en su teléfono (arm64).

```bash
scripts/gradle-cli.sh assembleDebug          # APK debug (com.marsan.chess.debug)
scripts/gradle-cli.sh testDebugUnitTest      # tests JVM (perft del motor, FEN, UCI)
scripts/gradle-cli.sh lintDebug              # informe en app/build/reports/lint-results-debug.txt
scripts/gradle-cli.sh assembleRelease        # comprueba R8/ProGuard
```

`scripts/gradle-cli.sh` existe porque `gradle/gradle-daemon-jvm.properties` pide un
JDK 21 de JetBrains que solo Android Studio resuelve; el script usa el JDK 21 local
y restaura el archivo al terminar. No editar ese archivo a mano.

## Estructura

```
engine/      Lógica de ajedrez pura (sin Android salvo GameController y StockfishEngine)
  Board, MoveGenerator     tablero (row 0 = fila 8, col 0 = columna a) y jugadas legales
  GameController           una partida: turnos, relojes, deshacer, fin, jugadas de la CPU
  StockfishEngine          proceso UCI; juego con Skill Level y análisis determinista
  ChessEngine, Evaluator   motor interno de RESPALDO (minimax) si Stockfish no arranca
  MoveReviewer             clasifica una jugada (mejor, imprecisión, error...) con Stockfish
  MoveCommentBuilder       redacta el comentario a partir de MoveReview (textos an2_*)
  FenConverter, UciMoves, SanFormatter   notaciones
data/        Room (db/Database.kt), modelos y repositorios
ui/          Activities: main (splash, idioma, menú, paletas), game (BoardView), prefs,
             stats, replay (grabaciones, replay + análisis, OpeningBook)
util/        PreferencesManager, LocaleHelper, SoundManager, PieceAssets, extensiones
```

## Reglas importantes

- **Base de datos**: usa `fallbackToDestructiveMigration`. Cambiar cualquier `@Entity`
  sin escribir una `Migration` y subir `version` BORRA los datos de los usuarios.
  Las tablas `arcade_progress` y `tutorial_progress` no se usan pero se conservan
  por eso. Los enums `GameResult`/`GameMode` se guardan por nombre: no renombrarlos.
- **Textos**: todo texto visible va en `res/values/` (ES) y `res/values-en/` (EN) con
  las mismas claves. `strings.xml` = general, `strings_analysis.xml` = replay y análisis.
  Los textos `an2_*` y `piece_*` se piden por nombre (`getIdentifier`), Lint no los ve:
  están protegidos en `res/raw/keep.xml`. No escribir texto fijo en layouts.
- **Stockfish**: binario `app/src/main/jniLibs/arm64-v8a/libstockfish.so`, se ejecuta
  desde `nativeLibraryDir` (SELinux) y necesita `useLegacyPackaging = true`.
  En juego, la fuerza se regula con `Skill Level` (UCI_Elo tiene mínimo 1320).
  El análisis es determinista a propósito (1 hilo, hash limpio por jugada, límite
  de nodos): la misma jugada debe recibir siempre la misma nota.
- **Perspectivas**: las puntuaciones de Stockfish se normalizan a BLANCAS; `GameState.result`
  es siempre desde `playerColor` (en 2 jugadores, el Jugador 1).
- **Estilo de pieza**: `PieceAssets` es el único mapeo estilo → imagen
  (1 clásico, 2 Unicode, 3 Lichess por defecto).
- **Edge-to-edge** (targetSdk 35): cada pantalla aplica `applySystemBarsPadding()` a su raíz
  (MainActivity maneja sus propios insets).
- Antes de tocar `Board`/`MoveGenerator`, correr los tests perft: cualquier error en
  enroque, al paso o coronación cambia los conteos.
