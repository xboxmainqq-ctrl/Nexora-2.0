package ru.nexora.gameplay.npcs;
import java.nio.file.*;
/** Export actual 64x64 atlas bytes and captions for a client-independent preview. */
public class ExportNpcSkins {
    public static void main(String[] args)throws Exception{
        Path out=Path.of(args[0]);Files.createDirectories(out);
        StringBuilder manifest=new StringBuilder();
        for(Station s:Station.ALL){
            Files.write(out.resolve(s.id()+".rgba"),NpcSkin.create(s).getByteArray("Data"));
            manifest.append(s.id()).append('\t').append(s.title()).append('\t').append('/').append(s.action()).append('\n');
        }
        Files.writeString(out.resolve("manifest.tsv"),manifest);
    }
}
