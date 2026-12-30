package vn.tcn.vending.uartread;

import android.view.InputDevice;
import android.view.KeyEvent;

/** Accept one internal identifier from the USB reader, never payment track data. */
final class CardReader {
    private final StringBuilder buffer=new StringBuilder();
    private boolean invalid;
    private long last;

    boolean owns(KeyEvent event) {
        return matches(event.getDevice());
    }
    static boolean matches(InputDevice device) {
        return device!=null && "IC Reader IC Reader".equalsIgnoreCase(device.getName().trim());
    }

    String read(KeyEvent event) {
        if(event.getAction()!=KeyEvent.ACTION_DOWN || event.getRepeatCount()!=0) return null;
        if(event.getEventTime()-last>800) { buffer.setLength(0); invalid=false; }
        last=event.getEventTime();
        int key=event.getKeyCode();
        if(key==KeyEvent.KEYCODE_ENTER || key==KeyEvent.KEYCODE_NUMPAD_ENTER || key==KeyEvent.KEYCODE_TAB) {
            String code=buffer.toString();
            buffer.setLength(0);
            boolean valid=!invalid && code.matches("[0-9A-Za-z]{4,32}");
            invalid=false;
            return valid ? code : "";
        }
        if(KeyEvent.isModifierKey(key)) return null;
        int ch=event.getUnicodeChar();
        if(buffer.length()>=32 || ch<1 || ch>127) invalid=true;
        else buffer.append((char)ch);
        return null;
    }
}
