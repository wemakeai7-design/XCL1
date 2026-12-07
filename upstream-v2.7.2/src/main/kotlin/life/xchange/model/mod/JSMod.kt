package life.xchange.model.mod

import java.nio.file.Path
import kotlin.io.path.name

class JSMod(path: Path, name: ModName = ModName(path.name)) : Mod(path, name) {
    override val passages: Set<Passage> = setOf()
}