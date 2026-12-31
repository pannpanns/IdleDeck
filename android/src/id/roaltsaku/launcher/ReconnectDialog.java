package id.roaltsaku.launcher;

// Match only the centered dark Roblox dialog with outlined Leave and white Reconnect.
final class ReconnectDialog {
    private static boolean panel(int c) {
        return Math.abs((c>>16&255)-57)<10 && Math.abs((c>>8&255)-59)<10 && Math.abs((c&255)-61)<10;
    }
    private static int sample(int[] p,int r,int x,int y) {
        return p[(90+Math.round(y*r/100f))*320+160+Math.round(x*r/100f)];
    }
    static int find(int[] p) {
        for(int r=100;r>=52;r--) {
            int y=90+Math.round(43*r/100f);
            if ((p[y*320+160+Math.round(10*r/100f)]&255)<225) continue;
            int bg=0,white=0,title=0,text=0,leave=0,body=0,edge=0;
            for(int x=-94;x<=94;x+=4) {
                for(int h:new int[]{-58,-42,25,57}) if(panel(sample(p,r,x,h))) bg++;
                if(Math.abs(x)<31) for(int h=-54;h<=-46;h++) if((sample(p,r,x,h)&255)>137) title++;
                if(Math.abs(x)<80) for(int h=-16;h<=12;h+=2) if((sample(p,r,x,h)&255)>100) body++;
            }
            if(bg<165 || title<12 || body<16) continue;
            for(int x=9;x<84;x+=2) {
                for(int h:new int[]{39,47}) {
                    if((sample(p,r,x,h)&255)>219) white++;
                    if(panel(sample(p,r,-x,h))) leave++;
                }
                if(x>28 && x<64) for(int h=40;h<=46;h++) if((sample(p,r,x,h)&255)<205) text++;
                for(int h=49;h<=53;h++) if((sample(p,r,-x,h)&255)>80) edge++;
            }
            // At tablet density the thin Leave outline can disappear after downsampling.
            // Require both labels and the white button terminating at its expected edge.
            int label=0, below=0;
            if(r>=58 && r<=62) {
                for(int x=10;x<82;x++) {
                    if(panel(sample(p,r,x,56))) below++;
                    if(x>=32 && x<=60)
                        for(int h=40;h<=46;h++) if((sample(p,r,-x,h)&255)>90) label++;
                }
            }
            if(white>=64 && leave>=61 && text>=4 && text<105 && (edge>=14 || (label>=6 && below>=65)))
                return y*320+160+Math.round(46*r/100f);
        }
        return 0;
    }
}
