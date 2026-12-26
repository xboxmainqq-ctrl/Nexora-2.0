import ru.nexora.gameplay.arenaevents.ArenaLayout;
import java.io.*;
public class ExportArena{
    public static void main(String[] args)throws Exception{
        var a=new ArenaLayout();
        try(var out=new DataOutputStream(new BufferedOutputStream(new FileOutputStream(args[0])))){
            out.writeInt(ArenaLayout.R);out.writeInt(ArenaLayout.MIN_Y);out.writeInt(ArenaLayout.TOP);
            for(int x=-ArenaLayout.R;x<=ArenaLayout.R;x++)for(int z=-ArenaLayout.R;z<=ArenaLayout.R;z++)for(int y=ArenaLayout.MIN_Y;y<=ArenaLayout.TOP;y++)out.writeShort(a.get(x,y,z));
        }
    }
}
