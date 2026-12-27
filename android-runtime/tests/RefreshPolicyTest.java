package org.haqt.android;
public class RefreshPolicyTest {
 static void check(boolean yes){if(!yes)throw new AssertionError();}
 public static void main(String[] args){
  check(RefreshPolicy.scrollBusy(true,5000,0));
  check(RefreshPolicy.scrollBusy(false,1300,1001));
  check(!RefreshPolicy.scrollBusy(false,1300,1000));
  check(!RefreshPolicy.scrollBusy(false,1300,-1));
  check(!RefreshPolicy.refreshPlayers(true,false,true,true,19000,0));
  check(RefreshPolicy.refreshPlayers(true,false,true,true,20000,0));
  check(RefreshPolicy.refreshPlayers(true,false,false,true,1,0));
  check(RefreshPolicy.refreshPlayers(true,false,true,false,1,0));
  check(RefreshPolicy.refreshPlayers(false,false,true,true,1,0));
  check(RefreshPolicy.refreshPlayers(true,true,true,true,1,0));
  System.out.println("10 scroll and browse refresh policy assertions passed");
 }
}
