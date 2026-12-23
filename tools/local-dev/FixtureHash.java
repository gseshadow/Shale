import java.io.*;
import org.mindrot.jbcrypt.BCrypt;
class FixtureHash {
    public static void main(String[] args) throws IOException {
        var input = new BufferedReader(new InputStreamReader(System.in));
        System.out.println(BCrypt.hashpw(input.readLine(),BCrypt.gensalt(12)));
    }
}
