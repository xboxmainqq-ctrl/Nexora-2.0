package ru.nexora.gameplay.donate;

import org.junit.jupiter.api.Test;
import ru.nexora.players.storage.GameplayRepository.CaseType;
import ru.nexora.players.storage.GameplayRepository.Reward;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;
import static ru.nexora.gameplay.donate.CaseOpeningFlow.*;

class CaseOpeningFlowTest {
 private static final long NOW=100000;
 private static final Reward REWARD=new Reward("1000000 монет",false);
 @Test void cannotAnimateOrRevealBeforeCommitAndOnlyOneBusyOpening(){
  CaseOpeningFlow flow=new CaseOpeningFlow();UUID p=UUID.randomUUID();
  var b=flow.begin(p,CaseType.TREASURY,null,NOW);assertEquals(Decision.STARTED,b.decision());
  assertNull(flow.receipt(b.ticket()));assertNull(flow.finish(b.ticket(),true,NOW));
  assertEquals(Decision.BUSY,flow.begin(p,CaseType.TREASURY,null,NOW).decision());
  assertTrue(flow.commit(b.ticket(),REWARD));assertFalse(flow.commit(b.ticket(),new Reward("wrong",false)));
  assertEquals(REWARD,flow.receipt(b.ticket()).reward());
  assertEquals(Decision.BUSY,flow.begin(p,CaseType.NXCOINS,null,NOW+10).decision());
  assertEquals(REWARD,flow.finish(b.ticket(),true,NOW+1000).reward());assertNull(flow.finish(b.ticket(),true,NOW+1001));
  assertNull(flow.takeNotice(p,NOW+1001));
 }
 @Test void confirmationConsumedAndOldUiCannotChargeAgain(){
  CaseOpeningFlow flow=new CaseOpeningFlow();UUID p=UUID.randomUUID();
  var old=flow.issue(p,CaseType.TREASURY,NOW);
  var fresh=flow.issue(p,CaseType.NXCOINS,NOW);
  assertEquals(Decision.STALE,flow.begin(p,CaseType.TREASURY,old.nonce(),NOW).decision());
  assertEquals(Decision.STALE,flow.begin(p,CaseType.PRIVILEGE,fresh.nonce(),NOW).decision());
  assertEquals(Decision.STALE,flow.begin(UUID.randomUUID(),CaseType.NXCOINS,fresh.nonce(),NOW).decision());
  var b=flow.begin(p,CaseType.NXCOINS,fresh.nonce(),NOW);assertEquals(Decision.STARTED,b.decision());
  assertTrue(flow.commit(b.ticket(),REWARD));flow.finish(b.ticket(),true,NOW+5000);
  assertEquals(Decision.STALE,flow.begin(p,CaseType.NXCOINS,fresh.nonce(),NOW+6000).decision());
  var explicit=flow.issue(p,CaseType.TREASURY,NOW);
  var typed=flow.begin(p,CaseType.TREASURY,null,NOW);assertEquals(Decision.STARTED,typed.decision());
  assertTrue(flow.fail(typed.ticket()));
  assertEquals(Decision.STALE,flow.begin(p,CaseType.TREASURY,explicit.nonce(),NOW).decision());
 }
 @Test void expiredAndInvalidatedMenuNeverCharge(){
  CaseOpeningFlow flow=new CaseOpeningFlow();UUID p=UUID.randomUUID();
  var c=flow.issue(p,CaseType.TREASURY,NOW);
  assertEquals(Decision.STALE,flow.begin(p,CaseType.TREASURY,c.nonce(),NOW+120000).decision());
  var c2=flow.issue(p,CaseType.TREASURY,NOW);flow.invalidate(p);
  assertEquals(Decision.STALE,flow.begin(p,CaseType.TREASURY,c2.nonce(),NOW).decision());
 }
 @Test void quitBeforeCommitRetainsBusyAndRecoversReceiptExactlyOnce(){
  CaseOpeningFlow flow=new CaseOpeningFlow();UUID p=UUID.randomUUID();
  var b=flow.begin(p,CaseType.PRIVILEGE,null,NOW);
  flow.quit(p,NOW+1);assertTrue(flow.detached(b.ticket()));
  assertEquals(Decision.BUSY,flow.begin(p,CaseType.TREASURY,null,NOW+2).decision());
  assertTrue(flow.commit(b.ticket(),REWARD));assertNull(flow.finish(b.ticket(),false,NOW+3));
  assertNull(flow.receipt(b.ticket()));
  assertEquals(REWARD,flow.takeNotice(p,NOW+4).reward());
  assertNull(flow.takeNotice(p,NOW+4));
  assertEquals(Decision.STARTED,flow.begin(p,CaseType.TREASURY,null,NOW+5).decision());
 }
 @Test void quitDuringAnimationCancelsEveryOldFrameAndShowsStoredReceiptOnJoin(){
  CaseOpeningFlow flow=new CaseOpeningFlow();UUID p=UUID.randomUUID();
  var b=flow.begin(p,CaseType.NXCOINS,null,NOW);
  assertTrue(flow.commit(b.ticket(),REWARD));
  flow.quit(p,NOW+100);
  assertNull(flow.receipt(b.ticket()));
  assertNull(flow.finish(b.ticket(),true,NOW+101));
  assertEquals(REWARD,flow.takeNotice(p,NOW+102).reward());assertNull(flow.takeNotice(p,NOW+102));
  var next=flow.begin(p,CaseType.NXCOINS,null,NOW+103);assertEquals(Decision.STARTED,next.decision());
  assertFalse(flow.commit(b.ticket(),REWARD));assertFalse(flow.fail(b.ticket()));assertNull(flow.finish(b.ticket(),true,NOW+104));
  assertTrue(flow.commit(next.ticket(),REWARD));
 }
 @Test void lateDatabaseFailureCannotEraseCommittedRewardAndNoticeExpiresOnlyFromMemory(){
  CaseOpeningFlow flow=new CaseOpeningFlow();UUID p=UUID.randomUUID();
  var a=flow.begin(p,CaseType.TREASURY,null,NOW);assertTrue(flow.fail(a.ticket()));
  var b=flow.begin(p,CaseType.TREASURY,null,NOW);assertTrue(flow.commit(b.ticket(),REWARD));
  assertFalse(flow.fail(b.ticket()));flow.quit(p,NOW);
  flow.prune(NOW+24*3600000L);
  assertNull(flow.takeNotice(p,NOW+24*3600000L)); // DB history remains untouched.
 }
}
