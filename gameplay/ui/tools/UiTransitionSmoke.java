package smoke;
import cn.nukkit.*;
import cn.nukkit.plugin.PluginBase;
import cn.nukkit.network.SourceInterface;
import cn.nukkit.network.session.NetworkPlayerSession;
import cn.nukkit.network.protocol.*;
import cn.nukkit.network.protocol.types.inventory.*;
import cn.nukkit.network.protocol.types.inventory.itemstack.request.*;
import cn.nukkit.network.protocol.types.inventory.itemstack.request.action.*;
import cn.nukkit.event.server.DataPacketReceiveEvent;
import cn.nukkit.event.player.PlayerFormRespondedEvent;
import cn.nukkit.form.window.FormWindowSimple;
import cn.nukkit.inventory.*;
import cn.nukkit.item.Item;
import cn.nukkit.utils.BinaryStream;
import ru.nexora.gameplay.ui.ChestUI;
import java.net.InetSocketAddress;
import java.util.*;

public final class UiTransitionSmoke extends PluginBase {
 private static final SourceInterface STUB=new SourceInterface(){
  public NetworkPlayerSession getSession(InetSocketAddress a){return null;}
  public int getNetworkLatency(Player p){return 0;}
  public void close(Player p){}public void close(Player p,String r){}public void setName(String name){}
  public boolean process(){return true;}public void shutdown(){}public void emergencyShutdown(){}
 };
 static final class Fake extends Player {
  final UUID uuid=UUID.randomUUID();final List<DataPacket> packets=new ArrayList<>();final List<String> messages=new ArrayList<>();
  FormWindowSimple lastForm;boolean fakeIdle;
  Fake(){super(STUB,1L,new InetSocketAddress("127.0.0.1",19999));
   this.protocol=GameVersion.V1_26_60.getProtocol();this.gameVersion=GameVersion.V1_26_60;this.spawned=true;
   this.inventory=new PlayerInventory(this);this.offhandInventory=new PlayerOffhandInventory(this);this.addDefaultWindows();
   this.setLevel(getServer().getLevelByName("nexora_hub"));this.x=0.5;this.y=71;this.z=15.5;
   for(int x=-1;x<=1;x++)for(int z=-1;z<=1;z++)getLevel().loadChunk(x,z,true);
  }
  @Override public UUID getUniqueId(){return uuid;}
  @Override public String getName(){return "UiTransitionSmoke";}
  @Override public boolean isAlive(){return true;}
  @Override public boolean isOnline(){return true;}
  @Override public boolean dataPacket(DataPacket p){packets.add(p);return true;}
  @Override public void sendMessage(String msg){messages.add(msg);}
  @Override public Optional<Inventory> getTopWindow(){return fakeIdle?Optional.of(getCraftingGrid()):super.getTopWindow();}
  @Override public int showFormWindow(cn.nukkit.form.window.FormWindow w){if(w instanceof FormWindowSimple simple)lastForm=simple;return super.showFormWindow(w);}
  void clientClose(Inventory i){this.closingWindowId=getWindowId(i);removeWindow(i,true);this.closingWindowId=Integer.MIN_VALUE;}
 }
 private Fake player; private ChestUI ui;private int selections;
 private void require(boolean v,String msg){if(!v)throw new IllegalStateException(msg);}
 private void check(Runnable r){try{r.run();}catch(Throwable e){getLogger().error("UI08_SMOKE_FAIL",e);}}
 private void later(int ticks,Runnable r){getServer().getScheduler().scheduleDelayedTask(this,()->check(r),ticks);}
 private Inventory menu(){
  var inv=player.getTopWindow().orElseThrow();
  require(inv.getType()==InventoryType.DOUBLE_CHEST&&player.getWindowId(inv)>=0,"menu not opened; "+player.messages);
  require(inv.getSize()==54,"wrong inventory size");return inv;
 }
 private void open(String title){ui.open(player,title,List.of(
    new ChestUI.Button(38,276,"PAGE LINK",q->{selections++;ui.open(q,"SECOND PAGE",List.of(new ChestUI.Button(38,264,"SECOND LINK",v->{selections++;v.sendMessage("success");})));})));
    require(ui.hasOpenOrPending(player),"pending menu missing; "+player.messages);
 }
 private DataPacketReceiveEvent packet(DataPacket p){var event=new DataPacketReceiveEvent(player,p);ui.packet(event);return event;}
 private ItemStackRequestPacket tap(Inventory inv,int slot,int netId,int req){
  ItemStackRequestPacket packet=new ItemStackRequestPacket();
  packet.getRequests().add(new ItemStackRequest(req,new ItemStackRequestAction[]{new TakeAction(1,
    new ItemStackRequestSlotData(ContainerSlotType.LEVEL_ENTITY,slot,netId,null),
    new ItemStackRequestSlotData(ContainerSlotType.CURSOR,0,0,null))},new String[0]));
  return packet;
 }
 @Override public void onEnable(){later(20,()->{
   ui=(ChestUI)getServer().getPluginManager().getPlugin("NEXORA_UI");player=new Fake();open("PAGE ONE");later(15,this::inPlace);
 });}
 private void inPlace(){
  Inventory inv=menu();int window=player.getWindowId(inv),oldNet=inv.getItem(38).getStackNetId();int start=player.packets.size();
  player.fakeIdle=true;
  require(packet(tap(inv,38,oldNet,100)).isCancelled(),"click with idle top not intercepted");
  player.fakeIdle=false;
  later(5,()->{
    Inventory newPage=menu();require(newPage==inv&&player.getWindowId(newPage)==window,"transition reopened chest");
    require(newPage.getItem(38).getCustomName().contains("SECOND LINK")&&newPage.getItem(38).getStackNetId()!=oldNet,"new page contents stale");
    require(selections==1&&player.packets.subList(start,player.packets.size()).stream().noneMatch(p->p instanceof ContainerClosePacket),"navigation emitted close");
    require(packet(tap(newPage,38,oldNet,101)).isCancelled(),"stale previous page packet not rejected");
    require(packet(tap(newPage,38,0,102)).isCancelled(),"unidentified stale page packet not rejected");
    later(3,()->{
      require(selections==1,"old page click activated successor");
      // Exact real mobile packet observed in the live /shop → /sell failure.
      int before=player.packets.size();
      ContainerClosePacket manual=new ContainerClosePacket();manual.windowId=window;manual.type=ContainerType.NONE;manual.wasServerInitiated=false;
      require(packet(manual).isCancelled(),"manual NONE close fell through");
      require(player.getWindowId(inv)<0,"manual close left old window");
      require(player.packets.subList(before,player.packets.size()).stream().anyMatch(p->p instanceof ContainerClosePacket c&&c.windowId==window&&!c.wasServerInitiated&&c.type==ContainerType.CONTAINER),"missing close response for live mobile NONE packet");
      open("AFTER MOBILE CLOSE");
      later(22,this::serverClose);
    });
  });
 }
 private ContainerClosePacket closePacket(int id,ContainerType type){ContainerClosePacket p=new ContainerClosePacket();p.windowId=id;p.type=type;p.wasServerInitiated=false;return p;}
 private void serverClose(){
   Inventory old=menu();int oldId=player.getWindowId(old);
   ui.close(player);open("AFTER SERVER CLOSE");
   int start=player.packets.size();
   later(20,()->{
     require(player.packets.subList(start,player.packets.size()).stream().noneMatch(p->p instanceof ContainerOpenPacket),"new window opened before close ack");
     require(packet(closePacket(-1,ContainerType.NONE)).isCancelled(),"ambiguous response not handled");
     require(player.packets.subList(start,player.packets.size()).stream().anyMatch(p->p instanceof ContainerClosePacket c&&c.windowId==oldId&&!c.wasServerInitiated),"server close ACK response missing");
     later(10,()->{
       Inventory next=menu();int nextId=player.getWindowId(next);
       require(next!=old&&nextId!=oldId,"new window didn't open after response");
       int n=player.packets.size();
       require(packet(closePacket(oldId,ContainerType.NONE)).isCancelled(),"old duplicate fell through");
       require(player.getWindowId(next)==nextId&&player.packets.size()==n,"duplicate old close modified new window");
       // No client close reaches us: independent open requests a close and waits for ACK.
       open("GHOST RECOVERY");
       later(10,()->{
          require(packet(closePacket(nextId,ContainerType.NONE)).isCancelled(),"ghost close ACK not consumed");
          later(12,()->{
             Inventory fresh=menu();int freshId=player.getWindowId(fresh);
             require(fresh!=next&&player.getWindowId(next)<0,"independent open kept invisible ghost");
             int m=player.packets.size();
             require(packet(closePacket(-1,ContainerType.NONE)).isCancelled(),"manual -1 not handled");
             require(!ui.hasOpenOrPending(player)&&player.getWindowId(fresh)<0,"manual -1 left stale menu");
             require(player.packets.subList(m,player.packets.size()).stream().anyMatch(p->p instanceof ContainerClosePacket c&&c.windowId==freshId&&!c.wasServerInitiated),"manual -1 response missing");
             open("FRESH FOURTH");
             later(22,()->{
                Inventory fourth=menu();require(fourth!=fresh,"repeat reopen failed");
                int fourthId=player.getWindowId(fourth);
                packet(new CommandRequestPacket());require(!ui.hasOpenOrPending(player),"command reset failed");
                require(packet(closePacket(fourthId,ContainerType.NONE)).isCancelled(),"command reset ACK missing");
                getLogger().info("UI082_HANDSHAKE_PASS: real mobile NONE exact close response, server close waits then acknowledges -1, duplicate ignored, independent reopen and normal client -1 recovery");
                formStart();
             });
          });
       });
     });
   });
 }
 private void formStart(){
  ui.onCommand(player,getServer().getCommandMap().getCommand("uimode"),"uimode",new String[]{"form"});
  ui.open(player,"FORM PAGE ONE",List.of(new ChestUI.Button(22,339,"FIRST BUTTON",q->{
     selections++;ui.open(q,"FORM PAGE TWO",List.of(new ChestUI.Button(22,340,"SECOND BUTTON",v->selections++)));
  })));
  later(12,this::form);
 }
 private void form(){
  FormWindowSimple old=player.lastForm;require(old!=null&&old.getTitle().contains("FORM PAGE ONE")&&player.formOpen,"form missing");
  int id=player.packets.stream().filter(p->p instanceof ModalFormRequestPacket).map(p->((ModalFormRequestPacket)p).formId).reduce((a,b)->b).orElseThrow();
  int choice=-1;for(int i=0;i<old.getButtons().size();i++)if(old.getButtons().get(i).getText().contains("FIRST BUTTON"))choice=i;
  require(choice>=0,"native form button missing");old.setResponse(player.protocol,Integer.toString(choice));player.formOpen=false;
  ui.formResponse(new PlayerFormRespondedEvent(player,id,old));
  later(8,()->{
    require(selections==2&&player.lastForm!=old&&player.lastForm.getTitle().contains("FORM PAGE TWO")&&player.formOpen,"form navigation failed");
    ui.close(player);require(!ui.hasOpenOrPending(player),"stale form state");
    getLogger().info("UI08_SMOKE_PASS: 54-slot in-place pages, stale stack IDs, matched close responses, deferred reopening, native form navigation.");
  });
 }
}
