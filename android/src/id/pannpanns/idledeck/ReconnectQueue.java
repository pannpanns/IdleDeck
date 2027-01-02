package id.pannpanns.idledeck;

import java.util.LinkedHashMap;

// UI thread only. No queued tap is sent without a fresh matching frame.
final class ReconnectQueue {
    private final LinkedHashMap<Integer,Long> waiting = new LinkedHashMap<>();
    private long onlineSince = -1, next;
    void reset() { onlineSince=-1; waiting.clear(); }
    void remove(int id) { waiting.remove(id); }
    void network(boolean online, long now) {
        if (!online) reset();
        else if (onlineSince<0) onlineSince=now;
    }
    boolean poll(int id, long now) {
        if(onlineSince<0) return false;
        waiting.entrySet().removeIf(e -> now-e.getValue()>20000);
        waiting.put(id,now);
        if(now-onlineSince<20000 || now<next || waiting.keySet().iterator().next()!=id) return false;
        waiting.remove(id);
        next=now+30000;
        return true;
    }
}
