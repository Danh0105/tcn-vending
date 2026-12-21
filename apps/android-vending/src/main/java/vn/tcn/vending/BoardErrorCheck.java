package vn.tcn.vending;

import java.io.IOException;
import java.util.Locale;
import tcn.protocol.*;

/** One instance per operator confirmation. No retries and no arbitrary writes. */
final class BoardErrorCheck {
    interface Port {
        long now();
        boolean allowed();
        int read(byte[] data, int ms) throws IOException;
        void write(Frame frame) throws IOException;
        void report(String line);
    }
    private final Port port;
    private final StreamingParser decoder = new StreamingParser();
    private final byte[] data = new byte[256];
    private boolean used;
    private int attempts;
    private long first63, first64;
    BoardErrorCheck(Port p) { port=p; }
    private void check() throws IOException {
        if (!port.allowed()) throw new IOException("Đã dừng hoặc hết quyền quản trị");
    }
    private long receive(int id, boolean ack, long until) throws IOException {
        long value=-1;
        while(port.now()<until) {
            check();
            int n=port.read(data,(int)Math.max(1,Math.min(120,until-port.now())));
            if(n<0 || n>data.length) throw new IOException("Lỗi đọc UART");
            if(n==0) continue;
            java.util.List<Frame> frames=decoder.feed(java.util.Arrays.copyOf(data,n));
            if(decoder.rejectedFrames()!=0) throw new IOException("Frame lỗi");
            for(Frame f:frames) {
                Response r=Response.decode(f);
                if("38".equals(r.code) || "20".equals(r.code)) continue;
                if("5".equals(r.code)) {
                    CashPaymentAdapter.Observation o=CashPaymentAdapter.decode(r);
                    if(o==null || o.balance==null || o.balance.signum()!=0)
                        throw new IOException("Số dư khác 0 hoặc chưa rõ");
                    if(id==5) value=0;
                    continue;
                }
                if(id<63 || !(ack?"36":"35").equals(r.code) ||
                   !Integer.toString(id).equals(r.field(1)) || f.fields.size()!=(ack?2:3))
                    throw new IOException("RX ngoài dự kiến hoặc sai ID: "+r.code);
                if(!ack && !r.field(2).matches("[0-9]{1,10}")) throw new IOException("Sai dữ liệu O"+id);
                long v=ack?0:Long.parseLong(r.field(2));
                if(v>4294967295L || (value!=-1 && value!=v)) throw new IOException("O"+id+" không nhất quán");
                value=v;
            }
            if(value>=0 && !decoder.hasPartialFrame()) return value;
        }
        if(id==0 && !decoder.hasPartialFrame()) return 0;
        throw new IOException("Thiếu "+(ack?"ACK RX36/":id==5?"RX":"RX35/")+id+" hoặc frame dở dang");
    }
    private long read(int id) throws IOException {
        check();
        Commands.Query q;
        switch(id) {
            case 5:q=Commands.Query.BALANCE;break;
            case 65:q=Commands.Query.BILL_TYPE_ENABLE;break;
            case 66:q=Commands.Query.COIN_TYPE_ENABLE;break;
            case 68:q=Commands.Query.MAX_ACCEPT_MONEY;break;
            case 63:q=Commands.Query.PAYMENT_COMMUNICATION_ERROR;break;
            case 64:q=Commands.Query.PAYMENT_ERROR_CODE;break;
            default:throw new IOException("Sai lệnh đọc");
        }
        port.write(Commands.query(q));
        return receive(id,false,port.now()+1800);
    }
    interface SavedLimit {
        boolean save();
        boolean available();
    }
    synchronized void changeLimit(int target,SavedLimit backup) {
        if(used) return;
        used=true;
        boolean attempted=false;
        try {
            if(target!=500000 && target!=60000) throw new IOException("Sai giá trị");
            port.report("TCN_P68_500000_V1 · Đơn vị bo");
            receive(0,false,port.now()+300);
            read(5);
            long old=read(68);
            port.report("O68 trước = "+old);
            if(old==target){port.report("Đã đúng giá trị, không ghi.");return;}
            if(target==500000 && old!=60000) throw new IOException("Giá trị ban đầu khác 60000");
            if(target==60000 && !backup.available()) throw new IOException("Thiếu bản sao O68");
            if(read(65)!=0 || read(66)!=0) throw new IOException("Cần tắt nhận tiền giấy và xu trước khi ghi");
            if(target==500000 && !backup.save()) throw new IOException("Không lưu được bản sao");
            read(5);
            if(read(68)!=old) throw new IOException("O68 vừa thay đổi");
            check();
            attempted=true;
            port.write(Frame.build(target==500000?"|P|68|500000|":"|P|68|60000|"));
            receive(68,true,port.now()+1800);
            port.report("ACK RX36/68");
            long actual=read(68);
            port.report("O68 sau = "+actual);
            if(actual!=target) throw new IOException("Bo trả về giá trị khác yêu cầu");
            receive(0,false,port.now()+500);
            if(read(68)!=target) throw new IOException("O68 không ổn định");
            port.report("Đã đọc lại 2 lần: O68 = "+target+" (đơn vị bo)");
        } catch(IOException e) {
            port.report("Dừng: "+e.getMessage());
            if(attempted) port.report("Chưa xác minh. Giữ bảo trì, chỉ đọc lại O68. Không tự ghi lại.");
        }
    }
    private void clear(int id) throws IOException {
        if(id!=63+attempts || attempts>=2) throw new IOException("Sai thứ tự");
        check();
        attempts++;
        port.report("Gửi P"+id+" = 0");
        check();
        port.write(Frame.build(id==63?"|P|63|0|":"|P|64|0|"));
        receive(id,true,port.now()+1800);
        port.report("ACK RX36/"+id);
    }
    private void row(String label,int id,long v,long ref) {
        StringBuilder changed=new StringBuilder();
        for(int k=3;k>=0;k--) if((((v^ref) >>> (8*k))&255)!=0) changed.append(" B").append(k);
        port.report(String.format(Locale.US,"%s O%d  %02X %02X %02X %02X  %s",label,id,
            v>>>24,(v>>>16)&255,(v>>>8)&255,v&255,changed.length()==0?"-":changed.toString()));
    }
    synchronized void run() {
        if(used) return;
        used=true;
        try {
            port.report("Mốc   Mã    B3 B2 B1 B0  Đổi so với trước");
            receive(0,false,port.now()+300);
            read(5);
            first63=read(63);
            row("Trước",63,first63,first63);
            first64=read(64);
            row("Trước",64,first64,first64);
            if(first63==0 && first64==0) {port.report("Hai giá trị đã bằng 0. Không ghi.");return;}
            read(5);
            clear(63);
            clear(64);
            long start=port.now();
            for(int sec:new int[]{0,10,30,60}) {
                if(sec>0) receive(0,false,start+sec*1000L);
                long at=port.now()-start;
                String label=String.format(Locale.US,"%4.1fs",at/1000.0);
                row(label,63,read(63),first63);
                row(label,64,read(64),first64);
            }
            port.report("Đủ 4 mốc. ACK chỉ xác nhận phản hồi, hãy xem giá trị đọc lại.");
        } catch(IOException e) {
            port.report("Dừng: "+e.getMessage());
            if(attempts!=0) port.report("Có thể đã ghi một phần. Chỉ đọc lại, không tự gửi lại.");
        }
    }
}
