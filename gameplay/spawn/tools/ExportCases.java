import ru.nexora.gameplay.spawn.*;
import java.io.*;
public class ExportCases{
    public static void main(String[] args)throws Exception{
        var k=new CaseKioskLayout(new HubDecoration(new HubLayout()));
        try(var out=new PrintWriter(args[0],java.nio.charset.StandardCharsets.UTF_8)){
            for(var a:k.additions())out.printf("%s\t%d\t%d\t%d\t%d\t%d%n",a.kiosk().id(),a.point().x()-a.kiosk().x(),a.point().y()-HubLayout.FLOOR,a.point().z()-a.kiosk().z(),a.material().id(),a.material().data());
        }
    }
}
