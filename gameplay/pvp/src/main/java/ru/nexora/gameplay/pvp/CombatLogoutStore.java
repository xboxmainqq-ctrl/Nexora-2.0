package ru.nexora.gameplay.pvp;

import java.io.*;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;

/** One atomic file, no inventory or currency penalty and no repeated addition of tag time. */
final class CombatLogoutStore {
    record Pending(int seconds, long expires) {}
    private final Path file;
    private Map<UUID,Pending> records = new HashMap<>();

    CombatLogoutStore(Path file) throws IOException {
        this.file=file;
        if(!Files.exists(file))return;
        Properties p=new Properties();
        try(InputStream in=Files.newInputStream(file)){p.load(in);}
        for(String key:p.stringPropertyNames()){
            try{
                UUID id=UUID.fromString(key);
                String[] parts=p.getProperty(key).split(":",-1);
                int secs=Integer.parseInt(parts[0]);
                long expires=Long.parseLong(parts[1]);
                if(parts.length!=2||secs<1||secs>120||expires<=0)throw new IllegalArgumentException();
                records.put(id,new Pending(secs,expires));
            }catch(RuntimeException e){throw new IOException("Invalid combat logout entry: "+key,e);}
        }
    }

    Pending pending(UUID id,long now){
        Pending p=records.get(id);
        return p!=null&&p.expires()>now?p:null;
    }

    void record(UUID id,int seconds,long expires)throws IOException {
        if(seconds<1||seconds>120||expires<=0)throw new IllegalArgumentException();
        Map<UUID,Pending> next=new HashMap<>(records);
        next.put(id,new Pending(seconds,expires));
        commit(next);
    }
    void clear(UUID id)throws IOException {
        if(!records.containsKey(id))return;
        Map<UUID,Pending> next=new HashMap<>(records);
        next.remove(id);
        commit(next);
    }
    void purge(long now)throws IOException {
        Map<UUID,Pending> next=new HashMap<>(records);
        if(next.values().removeIf(p->p.expires()<=now))commit(next);
    }

    private void commit(Map<UUID,Pending> next)throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp=Files.createTempFile(file.getParent(),"combat-logout-",".tmp");
        try{
            Properties p=new Properties();
            next.forEach((id,entry)->p.setProperty(id.toString(),entry.seconds()+":"+entry.expires()));
            try(OutputStream out=Files.newOutputStream(tmp)){p.store(out,"NEXORA pending reconnect combat tags");}
            try(FileChannel channel=FileChannel.open(tmp,StandardOpenOption.WRITE)){channel.force(true);}
            Files.move(tmp,file,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
            records=next;
        }finally{Files.deleteIfExists(tmp);}
    }
}
