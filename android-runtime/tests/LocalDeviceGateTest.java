package org.haqt.android;
public class LocalDeviceGateTest {
  private static void expect(boolean b){if(!b)throw new AssertionError();}
  public static void main(String[] args){
    expect(LocalDeviceGate.listable("actual-local","actual-local",true,true,true,true));
    expect(!LocalDeviceGate.listable("old-unrelated-phone","actual-local",true,true,true,true));
    expect(!LocalDeviceGate.listable("actual-local","actual-local",true,false,true,true));
    expect(!LocalDeviceGate.listable("actual-local","actual-local",false,true,true,true));
    expect(!LocalDeviceGate.listable("private","",true,true,false,true));
    expect(LocalDeviceGate.listable("ordinary","",true,true,false,false));
    expect(!LocalDeviceGate.listable("","actual-local",true,true,false,false));
    System.out.println("7 strict local-player gate assertions passed");
  }
}
