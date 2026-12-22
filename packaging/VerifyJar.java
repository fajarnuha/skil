import java.util.zip.ZipFile;

/**
 * Links every class in a jar, which makes the JVM check its bytecode. Shrinkers can write classes that only fail once
 * they are used. Run with the jar on the classpath: java -cp app.jar VerifyJar.java app.jar
 */
class VerifyJar {
    public static void main(String[] args) throws Exception {
        int checked = 0, broken = 0;
        try (var jar = new ZipFile(args[0])) {
            for (var entry : jar.stream().filter(e -> e.getName().endsWith(".class") && !e.getName().startsWith("META-INF/")).toList()) {
                var name = entry.getName().substring(0, entry.getName().length() - ".class".length()).replace('/', '.');
                try {
                    Class.forName(name, false, ClassLoader.getSystemClassLoader()).getDeclaredMethods();
                } catch (VerifyError | ClassFormatError | IncompatibleClassChangeError e) {
                    broken++;
                    System.err.println(name + ": " + String.valueOf(e.getMessage()).lines().limit(3).toList());
                } catch (LinkageError e) {
                    // Optional integrations refer to classes that were never on the classpath.
                    System.out.println("skipped " + name + ": " + e);
                }
                checked++;
            }
        }
        System.out.println(checked + " classes checked, " + broken + " broken");
        if (broken > 0) System.exit(1);
    }
}
