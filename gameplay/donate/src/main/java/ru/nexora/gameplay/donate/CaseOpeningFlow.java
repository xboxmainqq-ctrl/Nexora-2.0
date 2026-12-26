package ru.nexora.gameplay.donate;

import ru.nexora.players.storage.GameplayRepository.CaseType;
import ru.nexora.players.storage.GameplayRepository.Reward;
import java.util.*;

/** Main-thread presentation lifecycle. The database, not this state, is the source of truth for rewards. */
final class CaseOpeningFlow {
    enum Decision { STARTED,BUSY,STALE }
    record Confirmation(UUID nonce,CaseType type,long expires){}
    record Ticket(UUID nonce,UUID player,CaseType type){}
    record Begin(Decision decision,Ticket ticket){}
    record Receipt(Ticket ticket,Reward reward){}
    private static final long CONFIRM_MS=120_000L, NOTICE_MS=24*3600_000L;
    private static final int NOTICE_CAP=2048;
    private static final class Active{
        final Ticket ticket;boolean detached;Receipt receipt;
        Active(Ticket ticket){this.ticket=ticket;}
    }
    private record Notice(Receipt receipt,long expires){}
    private final Map<UUID,Confirmation> confirms=new HashMap<>();
    private final Map<UUID,Active> active=new HashMap<>();
    private final LinkedHashMap<UUID,Notice> notices=new LinkedHashMap<>();

    Confirmation issue(UUID player,CaseType type,long now){
        Confirmation c=new Confirmation(UUID.randomUUID(),type,now+CONFIRM_MS);
        confirms.put(player,c);return c;
    }
    void invalidate(UUID player){confirms.remove(player);}
    Begin begin(UUID player,CaseType type,UUID confirmation,long now){
        if(active.containsKey(player))return new Begin(Decision.BUSY,null);
        if(confirmation!=null){
            Confirmation c=confirms.get(player);
            if(c==null||!c.nonce().equals(confirmation)||c.type()!=type||now>=c.expires())return new Begin(Decision.STALE,null);
        }
        // Consumed before database request; stale button or repeated click cannot open again later.
        confirms.remove(player);
        Ticket t=new Ticket(UUID.randomUUID(),player,type);
        active.put(player,new Active(t));
        return new Begin(Decision.STARTED,t);
    }
    private Active match(Ticket t){Active a=active.get(t.player());return a!=null&&a.ticket.equals(t)?a:null;}
    boolean commit(Ticket t,Reward reward){
        Active a=match(t);if(a==null||a.receipt!=null)return false;
        a.receipt=new Receipt(t,Objects.requireNonNull(reward));return true;
    }
    Receipt receipt(Ticket t){Active a=match(t);return a==null?null:a.receipt;}
    boolean detached(Ticket t){Active a=match(t);return a==null||a.detached;}
    boolean fail(Ticket t){
        Active a=match(t);
        if(a==null||a.receipt!=null)return false;
        active.remove(t.player(),a);return true;
    }
    Receipt finish(Ticket t,boolean connected,long now){
        Active a=match(t);if(a==null||a.receipt==null)return null;
        active.remove(t.player(),a);
        if(connected)return a.receipt;
        notices.put(t.player(),new Notice(a.receipt,now+NOTICE_MS));prune(now);return null;
    }
    void quit(UUID player,long now){
        confirms.remove(player);Active a=active.get(player);
        if(a==null)return;
        a.detached=true;
        if(a.receipt!=null)finish(a.ticket,false,now);
    }
    Receipt takeNotice(UUID player,long now){
        Notice n=notices.remove(player);return n==null||now>=n.expires()?null:n.receipt();
    }
    void prune(long now){
        confirms.values().removeIf(c->now>=c.expires());notices.values().removeIf(n->now>=n.expires());
        while(notices.size()>NOTICE_CAP)notices.remove(notices.keySet().iterator().next());
    }
    void clear(){confirms.clear();active.clear();notices.clear();}
}
