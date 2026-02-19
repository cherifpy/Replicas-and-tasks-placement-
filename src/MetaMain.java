import java.io.BufferedOutputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.PrintStream;

public class MetaMain {

    public static void main(String[] args) throws Exception {
        String[] instances = {
                "inst1-5j-10Nodes",
                "inst1-10j-50Nodes",
                "inst1-20j-50Nodes",
                "inst1-20j-100Nodes",
                "inst1-50j-100Nodes"
        };
        String[] versions = {/*"0", */"1"};
        for (String instance : instances) {
            for (String version : versions) {
                System.setOut(outputFile(instance + "_" + version+".txt"));
                Main.main(new String[]{instance, version});
                System.out.close();
            }
        }
    }

    protected static PrintStream outputFile(String name) throws FileNotFoundException {
        return new PrintStream(new BufferedOutputStream(new FileOutputStream(name)), true);
    }
}
