package ru.nexora.gameplay.npcs;

import java.util.List;

/** Fixed, original NEXORA 0.3 hub geometry. Commands are never derived from client data. */
public record Station(String id,String title,String action,int x,int z,float yaw,
                      int primary,int accent,int complexion,int hair) {
    public static final List<Station> ALL=List.of(
        new Station("guide","Проводник","menu",-6,16,270,0x7140ac,0x73dfed,0xe1b897,0x322c40),
        new Station("hunt","Охотник","hunt",5,16,90,0x9c3546,0xe5b955,0xc68a62,0x302724),
        new Station("shop","Торговец","shop",-35,-31,0,0x876b27,0xffd675,0xe4c3a0,0x59422c),
        new Station("sell","Скупщик","sell",-25,-31,0,0x876047,0xe6a66f,0x996c4e,0x302a31),
        new Station("auction","Аукционист","ah",-30,-28,0,0x44358d,0xf2bd68,0xd7b08b,0x372c43),
        new Station("dungeon","Смотритель данжей","dungeon",5,-16,180,0x68328f,0x7be6ef,0xe6b899,0x2d233b),
        new Station("arena","Мастер ивентов","arenaevent",-6,-16,180,0x913e35,0xf6d876,0xc38e6b,0x3c2b21),
        new Station("quests","Хранитель квестов","quests",25,-31,0,0x237889,0xa0e7f2,0xe0b597,0x65443e),
        new Station("farm","Фермер","farmer",35,-31,0,0x3e8753,0xe0d272,0xbf906c,0x4f382b),
        new Station("daily","Ежедневные задания","quests daily",30,-28,0,0xb66b2b,0xffd782,0xdeb38f,0x5f4034),
        new Station("cases","Кейс-мастер","cases",25,31,180,0x8343b3,0xf1adff,0xd3a484,0x2a233b),
        new Station("donate","Донат-мастер","donshop",35,31,180,0x3e52ac,0xc2b1ff,0xf1c6a9,0x393650),
        new Station("gift","Бонус-мастер","daily",30,28,180,0x976438,0xffd77c,0xc69270,0x3b2932),
        new Station("kits","Снабженец","kit",-35,31,180,0x307b6f,0x7fecd7,0xa87654,0x332a28),
        new Station("menu","Мастер сервера","menu",-25,31,180,0x9a415e,0xefa3c5,0xe8b998,0x665144),
        new Station("random","Искатель приключений","rtp",0,-51,0,0x815b39,0xffc674,0xd4a180,0x493729),
        new Station("exit","Страж портала","nexhub exit",0,50,180,0x3c596c,0x81d8f6,0xa17b63,0x282c3a)
    );
    public String label(){return "§d✦ §f"+title;}
    public String hint(){return "§7Нажать §8• §b/"+action;}
}
