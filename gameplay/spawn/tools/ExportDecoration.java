import ru.nexora.gameplay.spawn.*;
import java.io.*;
public class ExportDecoration{
    public static void main(String[] args)throws Exception{
        var original=new HubLayout();var decor=new HubDecoration(original);
        try(var out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(args[0])))){
            out.writeInt(HubLayout.R);out.writeInt(HubLayout.MIN_Y);out.writeInt(HubLayout.TOP);
            out.writeInt(decor.count());out.writeInt(decor.groups());
            for(int x=-HubLayout.R;x<=HubLayout.R;x++)for(int z=-HubLayout.R;z<=HubLayout.R;z++)for(int y=HubLayout.MIN_Y;y<=HubLayout.TOP;y++)out.writeShort(decor.get(x,y,z));
        }
    }
}
