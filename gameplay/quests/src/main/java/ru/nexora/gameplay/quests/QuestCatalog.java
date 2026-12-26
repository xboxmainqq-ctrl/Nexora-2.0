package ru.nexora.gameplay.quests;

import java.util.*;

final class QuestCatalog {
    enum Track { STORY, DAILY }
    enum Kind { WOOD, ORE, CROP, FISH, MOB, ALL }
    record Quest(String id, Track track, Kind kind, String title, String task, int icon,
                 int goal, long money, long coins, long keys) {
        String reward() {
            return "§6+"+money+" монет §8| §b+"+coins+" NXCoins §8| §e+"+keys+" кл.";
        }
    }

    static final List<Quest> STORY = List.of(
        new Quest("s1",Track.STORY,Kind.WOOD,"Первые шаги","Добудь 12 естественных брёвен",17,12,100,2,0),
        new Quest("s2",Track.STORY,Kind.ORE,"Подземный мир","Добудь 16 блоков руды",257,16,180,3,1),
        new Quest("s3",Track.STORY,Kind.CROP,"Первый урожай","Собери 32 спелых посева",296,32,220,4,0),
        new Quest("s4",Track.STORY,Kind.FISH,"Тихая заводь","Поймай 8 трофеев на удочку",346,8,200,4,1),
        new Quest("s5",Track.STORY,Kind.MOB,"Ночной дозор","Убей 15 враждебных мобов",267,15,350,5,1),
        new Quest("s6",Track.STORY,Kind.ORE,"Шахтёр-профи","Добудь всего 80 блоков руды",264,80,600,8,1),
        new Quest("s7",Track.STORY,Kind.CROP,"Золотые поля","Собери всего 160 спелых посевов",354,160,650,8,1),
        new Quest("s8",Track.STORY,Kind.MOB,"Защитник NEXORA","Убей всего 60 враждебных мобов",276,60,1000,15,2)
    );
    static final List<Quest> DAILY = List.of(
        new Quest("d1",Track.DAILY,Kind.WOOD,"Лесничий","Добудь 24 естественных бревна",17,24,80,1,0),
        new Quest("d2",Track.DAILY,Kind.ORE,"Рудокоп","Добудь 20 блоков руды",257,20,120,2,0),
        new Quest("d3",Track.DAILY,Kind.CROP,"Садовник","Собери 48 спелых посевов",296,48,100,1,0),
        new Quest("d4",Track.DAILY,Kind.FISH,"Удачный улов","Поймай 6 трофеев на удочку",346,6,100,2,0),
        new Quest("d5",Track.DAILY,Kind.MOB,"Охотник","Убей 12 враждебных мобов",267,12,150,2,0),
        new Quest("bonus",Track.DAILY,Kind.ALL,"Специалист дня","Получи награды пяти ежедневных заданий",130,5,300,5,1)
    );
    static final List<Quest> ALL = java.util.stream.Stream.concat(STORY.stream(),DAILY.stream()).toList();

    static Quest byId(String id) { return ALL.stream().filter(q->q.id().equals(id)).findFirst().orElse(null); }

    static int cap(Track track,Kind kind) {
        return ALL.stream().filter(q->q.track()==track&&q.kind()==kind).mapToInt(Quest::goal).max().orElse(0);
    }
}
