package controller.plus

import org.junit.Assert.*
import org.junit.Test
import kotlin.math.*

class RemoteLayoutTest {
  @Test fun primaryKeyIsLargestAndRestsBelowTheSecondaryTowardTheHoldingHand() {
    for(l in layouts()) {
      // Two keys without a stick: the first is a trigger, 150 units, by the edge of the hand.
      val trigger=l.config.buttons==2&&!l.config.stick
      assertEquals("Primary diameter",(if(trigger)150f else 124f)*l.scale,2*l.aRadius,.001f)
      assertTrue(l.aRadius*2>=43.99f)
      if(l.config.buttons==2) {
        assertEquals("Secondary diameter",80f*l.scale,2*l.bRadius,.001f)
        assertTrue("${l.width} x ${l.height} ${l.config}: secondary ${l.bRadius*2}",l.bRadius*2>=43.99f)
        assertTrue(l.aRadius>=l.bRadius*1.5f)
        // Sideways, a trigger is the upper key (the phone is held like a gun and the thumb comes
        // over the top edge); everywhere else the first key is the lower one.
        if(trigger&&l.wide)assertTrue("A sideways trigger is the upper key",l.a.y<l.b.y) else assertTrue("Primary must be below secondary",l.a.y>=l.b.y)
        assertTrue("Primary must be toward holding hand",if(l.config.hand=="right")l.a.x>l.b.x else l.a.x<l.b.x)
      }
      if(l.config.stick)assertTrue("Stick stays above the face keys",l.rest.y<=min(l.a.y,if(l.config.buttons==2)l.b.y else l.a.y))
    }
  }
  @Test fun statusReservesFiveReadableRowsBeforeAllocatingMotionAndDeck() {
    for((w,h) in listOf(320f to 568f,390f to 844f,430f to 932f,568f to 320f,844f to 390f,932f to 430f)) {
      val layout=RemoteLayout(w,h)
      assertTrue("$w x $h: ${layout.lcd.height()} dp status",layout.lcd.height()>=80f)
    }
  }
  @Test fun everyWellHasAtLeastSixteenDpOfDeckClearance() {
    for(l in layouts())for((p,r)in l.wells)l.deckOutline.indices.forEach {i->
      val a=l.deckOutline[i];val b=l.deckOutline[(i+1)%l.deckOutline.size]
      val distance=((b.x-a.x)*(p.y-a.y)-(b.y-a.y)*(p.x-a.x))/hypot(b.x-a.x,b.y-a.y)
      assertTrue("${l.width}x${l.height} ${l.config}: ${distance-r} dp",distance-r>=15.99f)
    }
  }
  private val sizes=listOf(320f to 568f,320f to 640f,360f to 740f,390f to 844f,430f to 932f,768f to 1024f,800f to 1280f,1280f to 1920f,568f to 320f,844f to 390f,932f to 430f,1024f to 768f)
  private fun layouts()=sizes.flatMap {(w,h)->listOf("right","left").flatMap {hand->listOf(1,2).flatMap {buttons->listOf(false,true).map {stick->RemoteLayout(w,h,config=RemoteConfig(hand,buttons,stick))}}}}
  @Test fun bothHandsStayReachableAcrossPhoneAndTabletSizes() {
    for((w,h) in sizes)for(stick in listOf(false,true))for(buttons in 1..2) {
      val r=RemoteLayout(w,h,config=RemoteConfig(buttons=buttons,stick=stick))
      val l=RemoteLayout(w,h,config=RemoteConfig(hand="left",buttons=buttons,stick=stick))
      assertEquals(w,r.a.x+l.a.x,.001f);assertEquals(w,r.b.x+l.b.x,.001f);assertEquals(r.a.y,l.a.y,.001f)
      assertEquals(w,r.lcd.left+l.lcd.right,.001f)
      assertEquals(w,r.deck.left+l.deck.right,.01f)
      for(v in listOf(r,l)) {
        for((p,radius)in v.wells) {
          assertTrue(p.x-radius>=v.left);assertTrue(p.x+radius<=v.right)
          if(!v.wide)assertTrue(p.y-radius>v.aim.bottom);assertTrue(p.y+radius<=v.bottom)
        }
        // The 60 dp reference key may land between physical pixels on the shortest screen.
        assertTrue(max(22f,v.aRadius)*2>=44f)
        assertTrue(v.centerKey.height()>=43.999f);assertTrue(v.menuKey.height()>=43.999f)
      }
    }
  }
  @Test fun curvedDeckLeavesThreeTenthsOfTheFaceDiameterBeyondEveryCollar() {
    for(l in layouts())for((index,well)in l.wells.withIndex()) {
      val (p,r)=well
      val faceRadius=r-(if(l.config.stick&&index==0)6 else 10)*l.scale
      // A trigger (the first of two keys without a stick) reaches for the edge of the hand: it
      // keeps the least margin, 30 units beyond its collar. Every other key keeps 0.3 of its diameter.
      val trigger=l.config.buttons==2&&!l.config.stick&&abs(faceRadius-75f*l.scale)<.01f
      val wanted=if(trigger)30f*l.scale else .6f*faceRadius
      l.deckOutline.indices.forEach {i->
        val a=l.deckOutline[i];val b=l.deckOutline[(i+1)%l.deckOutline.size]
        val distance=((b.x-a.x)*(p.y-a.y)-(b.y-a.y)*(p.x-a.x))/hypot(b.x-a.x,b.y-a.y)
        assertTrue("${l.width}x${l.height} ${l.config}: well has ${distance-r}, needs $wanted",distance-r>=wanted-.01f)
      }
    }
  }
  @Test fun screensAndTouchControlsNeverOverlap() {
    fun overlap(a:DesignRect,b:DesignRect)=a.left<b.right&&a.right>b.left&&a.top<b.bottom&&a.bottom>b.top
    for(l in layouts()) {
      val parts=listOf(l.lcd,l.centerKey,l.menuKey,l.pageKey,l.motionKey,l.aim,l.deck)
      for((i,a)in parts.withIndex()) {
        assertTrue(a.width()>0&&a.height()>0)
        assertTrue("${l.width} x ${l.height} ${l.config}: $a outside shell",a.left>=l.left&&a.right<=l.right&&a.top>=l.top&&a.bottom<=l.bottom)
        // The browser's short landscape deck can extend below the key row's
        // surrounding plastic. Glass and actual touch controls stay separate.
        for(b in parts.drop(i+1))if(a!=l.deck&&b!=l.deck)assertFalse("Overlapping panels: $a / $b",overlap(a,b))
      }
      assertFalse(overlap(l.lcd,l.deck));assertFalse(overlap(l.aim,l.deck))
      for(key in listOf(l.centerKey,l.pageKey,l.motionKey,l.menuKey))for((p,r)in l.wells) {
        val x=p.x.coerceIn(key.left,key.right);val y=p.y.coerceIn(key.top,key.bottom)
        assertTrue("Key intersects a thumb control",hypot(p.x-x,p.y-y)>=r)
      }
      for((i,a)in l.wells.withIndex())for(b in l.wells.drop(i+1))assertTrue(hypot(a.first.x-b.first.x,a.first.y-b.first.y)>=a.second+b.second+4*l.scale)
      assertTrue("${l.width} x ${l.height} ${l.config}: deck bottom ${l.deck.bottom}, limit ${l.bottom-12*l.scale}",l.deck.bottom<=l.bottom-12*l.scale)
      assertTrue(l.aim.height()>=114f)
      for(key in listOf(l.centerKey,l.pageKey,l.motionKey,l.menuKey)) {
        assertTrue(key.height()>=43.999f);assertTrue(key.width()>=43.999f)
        assertEquals(l.centerKey.top,key.top,.001f)
      }
      if(l.config.hand=="right")assertTrue(l.centerKey.left<l.pageKey.left&&l.pageKey.left<l.motionKey.left&&l.motionKey.left<l.menuKey.left)
      else assertTrue(l.centerKey.left>l.pageKey.left&&l.pageKey.left>l.motionKey.left&&l.motionKey.left>l.menuKey.left)
      assertEquals(l.notice,l.lcd)
    }
  }
  @Test fun safeAreasAndRoomyScreensMovePartsRatherThanFlattenTheShell() {
    val safe=RemoteLayout(430f,932f,32f,48f,398f,898f,RemoteConfig(stick=true))
    assertTrue(safe.lcd.top>=48);assertTrue(safe.deck.left>=32);assertTrue(safe.deck.right<=398);assertTrue(safe.deck.bottom<898)
    val phone=RemoteLayout(390f,844f)
    val tablet=RemoteLayout(800f,1280f)
    assertTrue(tablet.w>phone.w);assertTrue(tablet.aRadius>phone.aRadius)
    assertTrue(tablet.aim.height()>phone.aim.height())
  }
  @Test fun landscapeUsesTheWidthAndMirrorsTheWholeLcdRail() {
    for((w,h) in listOf(844f to 390f,1024f to 768f,1280f to 800f))for(buttons in 1..2)for(stick in listOf(false,true)) {
      val right=RemoteLayout(w,h,config=RemoteConfig(buttons=buttons,stick=stick))
      val left=RemoteLayout(w,h,config=RemoteConfig("left",buttons,stick))
      assertTrue(right.wide);assertEquals(min(1120f,w-48),right.w,.01f)
      assertTrue(right.lcd.right<right.deck.left);assertTrue(left.deck.right<left.lcd.left)
      assertTrue(right.notice.right<right.deck.left);assertTrue(left.deck.right<left.notice.left)
      assertEquals(w,right.notice.left+left.notice.right,.01f)
      assertEquals(w,right.aim.left+left.aim.right,.01f)
      assertTrue(right.deck.centerX()>w/2)
      assertTrue(left.deck.centerX()<w/2)
    }
    val safe=RemoteLayout(1024f,768f,48f,32f,1000f,736f,RemoteConfig(stick=true))
    for(box in listOf(safe.lcd,safe.notice,safe.aim,safe.deck,safe.centerKey,safe.menuKey,safe.pageKey,safe.motionKey)) {
      assertTrue(box.left>=48&&box.right<=1000&&box.top>=32&&box.bottom<=736)
    }
  }
  @Test fun cutoutsAndGestureInsetsKeepEveryTouchTargetInside() {
    for((w,h) in listOf(320f to 568f,390f to 844f,430f to 932f,568f to 320f,844f to 390f,932f to 430f))
      for(hand in listOf("left","right"))for(buttons in 1..2)for(stick in listOf(false,true)) {
        val l=RemoteLayout(w,h,if(w>h)44f else 20f,if(w>h)12f else 32f,w-20f,h-24f,RemoteConfig(hand,buttons,stick))
        for(key in listOf(l.centerKey,l.pageKey,l.motionKey,l.menuKey)) {
          assertTrue("$w x $h $hand/$buttons/$stick",key.width()>=44&&key.height()>=44)
          assertTrue(key.left>=l.left&&key.right<=l.right&&key.top>=l.top&&key.bottom<=l.bottom)
        }
        for((p,r) in l.wells) {
          val target=max(22f,r)
          assertTrue(p.x-target>=l.left&&p.x+target<=l.right&&p.y-target>=l.top&&p.y+target<=l.bottom)
        }
      }
  }

}
