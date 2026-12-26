"""Generate only the isolated ShaleDev launcher copy. Never modify packaged classes."""
from pathlib import Path
s=Path("shale-server/src/main/java/com/shale/server/controller")
lab=Path("target/p4dlab")
lab.mkdir(parents=True,exist_ok=True)
from shutil import copyfile
for name in ("DevWorkers.java","Launch.ps1","LocalBoot.java","LocalInvalidations.java","loopback.policy"):
    copyfile(Path("tools/local-dev")/name,lab/name)
src=(s/'DirectoryController.java').read_text()
for marker,phase in [('var u = new Unit(c, actor);','before'),('sessions.fenceDesktopWrite(c, actor);','pending'),('return ResponseEntity.ok().cacheControl','committed')]:
 if src.count(marker)!=1: raise RuntimeError("Unexpected directory boundary")
 src=src.replace(marker,'barrier("'+phase+'"); '+marker)
src=src.replace('    private final ServerRuntimeSessionState','''    private static void barrier(String phase) throws Exception {
        var dir=java.nio.file.Path.of("LAB_PATH");
        if (!java.nio.file.Files.deleteIfExists(dir.resolve(phase+".arm"))) return;
        java.nio.file.Files.createFile(dir.resolve("waiting"));
        for(int n=0;n<1200;n++) {
            if(java.nio.file.Files.deleteIfExists(dir.resolve("release"))) return;
            Thread.sleep(25);
        }
        throw new IllegalStateException();
    }
    private final ServerRuntimeSessionState''')
(lab/'DirectoryController.java').write_text(src.replace("LAB_PATH",lab.resolve().as_posix()),encoding='utf8')
t=(lab/'Launch.ps1').read_text()
assert '$classes="$state\\$kind-isolated-classes"' in t
t=t.replace('$classes="$state\\$kind-isolated-classes"', '$classes="$PSScriptRoot\\$kind-barrier-classes"').replace('$state\\$kind-isolated-classes\\DataSources.java','$classes\\DataSources.java')
(lab/'Barrier.ps1').write_text(t.replace('    & javac ','''    if($kind -eq 'Api'){$sources+="$PSScriptRoot\\DirectoryController.java"}
    & javac '''))