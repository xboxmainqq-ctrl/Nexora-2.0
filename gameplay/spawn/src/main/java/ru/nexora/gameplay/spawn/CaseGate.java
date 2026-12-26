package ru.nexora.gameplay.spawn;
import java.util.*;

/** Main-thread latch. An entry is consumed even when blocked; closing UI is not a new entry. */
final class CaseGate {
    enum Decision { NONE, OPEN, BLOCKED }
    private record Entry(String zone,long until){}
    private final Map<UUID,Entry> players=new HashMap<>();
    private final long cooldown;
    CaseGate(long cooldown){this.cooldown=cooldown;}
    Decision observe(UUID player,String zone,boolean eligible,long now){
        Entry old=players.get(player);
        long until=old==null?Long.MIN_VALUE:old.until();
        if(zone==null){
            if(until>now)players.put(player,new Entry(null,until));else players.remove(player);
            return Decision.NONE;
        }
        if(old!=null&&zone.equals(old.zone()))return Decision.NONE;
        boolean open=eligible&&now>=until;
        players.put(player,new Entry(zone,open?now+cooldown:until));
        return open?Decision.OPEN:Decision.BLOCKED;
    }
    boolean tap(UUID player,String zone,boolean eligible,long now){
        Entry old=players.get(player);
        if(!eligible||old!=null&&now<old.until())return false;
        players.put(player,new Entry(zone,now+cooldown));return true;
    }
    void clear(UUID player){players.remove(player);}
    void retain(Set<UUID> users){players.keySet().retainAll(users);}
    void clear(){players.clear();}
}
