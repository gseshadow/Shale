import java.nio.file.*;
import java.util.*;
import javax.tools.*;
import javax.lang.model.element.*;
import com.sun.source.tree.*;
import com.sun.source.util.*;

// JDK 21. No compilation output, annotation processing or application execution.
class Trace extends TreePathScanner<Void,String> {
    Trees trees;
    CompilationUnitTree unit;
    String file;
    String id(Element e) {
        return e instanceof ExecutableElement m ? task.getElements().getBinaryName((TypeElement)m.getEnclosingElement())+"#"+m : "";
    }
    void call(String from) {
        String to=id(trees.getElement(getCurrentPath()));
        if(from!=null && (to.startsWith("com.shale.") || to.matches("(java.sql|javax.sql|com.zaxxer|java.net.http)\\..*")))
            System.out.println("E\t"+from+"\t"+to);
    }
    public Void visitMethodInvocation(MethodInvocationTree n,String f){call(f);return super.visitMethodInvocation(n,f);}
    public Void visitMemberReference(MemberReferenceTree n,String f){call(f);return super.visitMemberReference(n,f);}
    public Void visitNewClass(NewClassTree n,String f){call(f);return super.visitNewClass(n,f);}
    public Void visitMethod(MethodTree n,String parent){
        var e=trees.getElement(getCurrentPath());
        String f=id(e);
        long line=unit.getLineMap().getLineNumber(trees.getSourcePositions().getStartPosition(unit,n));
        System.out.println("M\t"+f+"\t"+file+":"+line);
        if(parent!=null && f.contains("$")) System.out.println("E\t"+parent+"\t"+f);
        if(e instanceof ExecutableElement m && m.getEnclosingElement() instanceof TypeElement t)
            for(var i:t.getInterfaces()){
                var iface=task.getTypes().asElement(i);
                if(iface!=null) for(var a:iface.getEnclosedElements())
                    if(a instanceof ExecutableElement x && task.getElements().overrides(m,x,t))
                        System.out.println("I\t"+id(x)+"\t"+f);
            }
        return super.visitMethod(n,f);
    }
    JavacTask task;
    public static void main(String[] args) throws Exception {new Trace().run();}
    void run() throws Exception {
        var c=ToolProvider.getSystemJavaCompiler();
        int[] errors={0};
        try(var fm=c.getStandardFileManager(null,null,java.nio.charset.StandardCharsets.UTF_8)){
            var src=new ArrayList<Path>();
            for(String mod:List.of("core","contracts","data","desktop","ui","server","updater"))
                try(var paths=Files.walk(Path.of("shale-"+mod+"/src/main/java"))){
                    paths.filter(p->p.toString().endsWith(".java")&&!p.endsWith("module-info.java")).sorted().forEach(src::add);
                }
            try(var jars=Files.walk(Path.of(System.getProperty("user.home"),".m2","repository"))){
                fm.setLocationFromPaths(StandardLocation.CLASS_PATH,jars.filter(p->p.toString().endsWith(".jar") && !p.toString().endsWith("-sources.jar") && !p.toString().endsWith("-javadoc.jar") && (!p.toString().contains("openjfx") || p.toString().contains("21.0.4"))).sorted(Comparator.<Path,Boolean>comparing(p->p.toString().contains("slf4j-api-2.")).thenComparing(Path::toString).reversed()).toList());
            }
            task=(JavacTask)c.getTask(null,fm,d->{if(d.getKind()==Diagnostic.Kind.ERROR){errors[0]++;System.err.println(d.getCode()+" "+(d.getSource()==null?"":d.getSource().getName())+" "+d.getLineNumber());}},List.of("-Xmaxerrs","5000","-sourcepath","","-proc:none","-implicit:none"),null,fm.getJavaFileObjectsFromPaths(src));
            var units=task.parse();
            task.analyze();
            trees=Trees.instance(task);
            for(var u:units){
                unit=u;
                file=u.getSourceFile().getName().replace('\\','/');
                scan(u,null);
            }
            System.err.println("Resolution errors "+errors[0]);
        }
    }
}
