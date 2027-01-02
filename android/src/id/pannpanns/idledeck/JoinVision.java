package id.pannpanns.idledeck;

final class JoinVision {
    static int lum(int c){return ((c>>16&255)+(c>>8&255)+(c&255))/3;}
    static boolean blue(int c){return (c&255)>180 && (c>>16&255)<130 && (c>>8&255)<166;}
    static boolean home(int[] p){
        int bg=lum(p[18*320+153]),icons=0,bar=0;
        if(bg>53&&bg<224)return false;
        int neutral=0;
        for(int y=18;y<=50;y+=4)for(int x=26;x<=300;x+=5){
            int c=p[y*320+x];
            if(Math.abs((c>>16&255)-(c>>8&255))<6&&Math.abs((c&255)-(c>>8&255))<8&&Math.abs(lum(c)-bg)<9)neutral++;
        }
        if(neutral<285)return false;
        for(int y=4;y<14;y++){
            for(int x=26;x<63;x++)if(Math.abs(lum(p[y*320+x])-bg)>60)icons++;
            for(int x=141;x<225;x++)if(Math.abs(lum(p[y*320+x])-bg)>4)bar++;
        }
        return icons>18 && bar>320;
    }
    static boolean isDrawerJoin(int pos){
        if(pos<0)return false;
        int cx=pos%320, cy=pos/320;
        return cx>=185 && cy>=132;
    }
    static int buttonPos(int[] p){
        // Pass 1: full-width Join popup dialog (centered or left-shifted)
        int a=0,b=0,cxSum=0,rows=0;
        for(int y=90;y<=135;y++){
            int bestLen=0,bestStart=0,curLen=0,curStart=0,gap=0;
            for(int x=40;x<=280;x++){
                if(blue(p[y*320+x])){
                    if(curLen==0) curStart=x;
                    curLen++;
                    gap=0;
                    if(curLen>bestLen){bestLen=curLen;bestStart=curStart;}
                }else if(curLen>0 && gap==0){
                    gap=1;
                    curLen++;
                }else{
                    curLen=0;gap=0;
                }
            }
            if(bestLen>=65){
                if(a==0)a=y;
                b=y;
                cxSum+=bestStart+bestLen/2;
                rows++;
            }
        }
        if(rows>0&&b-a>=5&&b-a<=18){
            return ((a+b)/2)*320+(cxSum/rows);
        }
        // Pass 2: right-side Profile Drawer "Join" button (below experience card).
        // Strict y=132..179 excludes the "Unlock chat" button at y=110..120 when not in-game,
        // while catching right-side drawer Join buttons that sit near the very bottom edge.
        a=0;b=0;cxSum=0;rows=0;
        for(int y=132;y<=179;y++){
            int bestLen=0,bestStart=0,curLen=0,curStart=0,gap=0;
            for(int x=180;x<=305;x++){
                if(blue(p[y*320+x])){
                    if(curLen==0) curStart=x;
                    curLen++;
                    gap=0;
                    if(curLen>bestLen){bestLen=curLen;bestStart=curStart;}
                }else if(curLen>0 && gap==0){
                    gap=1;
                    curLen++;
                }else{
                    curLen=0;gap=0;
                }
            }
            if(bestLen>=30 && bestLen<=64){
                if(a==0)a=y;
                b=y;
                cxSum+=bestStart+bestLen/2;
                rows++;
            }
        }
        if(rows>0&&b-a>=4&&b-a<=18){
            return ((a+b)/2)*320+(cxSum/rows);
        }
        return -1;
    }
    static int button(int[] p){
        int pos=buttonPos(p);
        return pos<0?-1:pos/320;
    }
    static boolean chooser(int[] p){
        int n=0;
        for(int x:new int[]{118,202}){
            int s=0;for(int y=64;y<108;y++)for(int i=x-14;i<x+14;i++)if(blue(p[y*320+i]))s++;
            if(s>90)n++;
        }
        return n==2&&lum(p[115*320+160])<135;
    }
    static boolean hasErrorBanner(int[] p){
        int reds=0;
        for(int y=28;y<=48;y++)for(int x=32;x<=52;x++){
            int c=p[y*320+x];
            if((c>>16&255)>180 && (c>>8&255)<70 && (c&255)<70) reds++;
        }
        return reds>=12;
    }
    private static boolean hasBanner(int[] p){
        // Sample y=42 across x=140..280 (above Friends avatars at y=64 and right of "Friends (N) >")
        int bg=lum(p[18*320+153]);
        int hits=0;
        for(int x=140;x<=280;x+=10){
            if(Math.abs(lum(p[42*320+x])-bg)>12) hits++;
        }
        return hits>=8;
    }
    static int findAddFriends(int[] p){
        int ay = hasBanner(p) ? 126 : 78;
        return ay*320+58;
    }
    static boolean isSearchResultsPage(int[] p){
        // Pixel-verified on 640x360: pure left margin at (6, 40) is 19 (Dark) / 255 (Light),
        // never hitting cards or username text. Row 1 Card #1 sits at x=16..61, y=25..74.
        int bg=lum(p[40*320+6]);
        if(bg>53 && bg<224) return false;
        int cardLeft=0;
        for(int y=28;y<=64;y+=4)for(int x=20;x<=56;x+=4){
            if(Math.abs(lum(p[y*320+x])-bg)>12) cardLeft++;
        }
        return cardLeft>=30;
    }
    static boolean isAddFriendsPage(int[] p){
        if(isSearchResultsPage(p)) return false;
        int bg=lum(p[20*320+160]);
        if(bg>53 && bg<224) return false;
        int diffBar=0;
        for(int x=110;x<=210;x+=4){
            if(Math.abs(lum(p[12*320+x])-bg)>6) diffBar++;
        }
        if(diffBar<12) return false;
        // Require uniform neutral left & right margins (0% false positive on in-game HUDs)
        int marginNeutral=0;
        for(int y=30;y<=155;y+=15){
            for(int x=20;x<=65;x+=9){
                int c=p[y*320+x];
                int r=c>>16&255, g=c>>8&255, b=c&255;
                if(Math.abs(r-g)<6 && Math.abs(b-g)<8 && Math.abs(lum(c)-bg)<10) marginNeutral++;
            }
            for(int x=255;x<=300;x+=9){
                int c=p[y*320+x];
                int r=c>>16&255, g=c>>8&255, b=c&255;
                if(Math.abs(r-g)<6 && Math.abs(b-g)<8 && Math.abs(lum(c)-bg)<10) marginNeutral++;
            }
        }
        return marginNeutral>=90;
    }
    static String patch(int[] p,int x,int y,int sx,int sy){
        StringBuilder s=new StringBuilder();
        for(int j=-4;j<=4;j++)for(int i=-4;i<=4;i++){
            int k=(y+sy*j)*320+x+sx*i;
            for(int shift=0;shift<24;shift+=8){
                int c=((p[k]>>shift&255)+(p[k+1]>>shift&255)+(p[k+320]>>shift&255)+(p[k+321]>>shift&255))/4;
                s.append((char)(33+c/4));
            }
        }
        return s.toString();
    }
    static String face(int[] p,int x,int y){return patch(p,x,y,2,2);}
    static String art(int[] p,int cx,int cy){
        int px=Math.max(56,Math.min(262,cx));
        int py=Math.max(20,Math.min(158,cy-46));
        return patch(p,px,py,14,5);
    }
    static String art(int[] p,int y){return art(p,160,y);}
    static int diff(String a,String b){
        if(a.length()!=b.length()||a.isEmpty())return 999;
        int d=0;for(int i=0;i<a.length();i++)d+=Math.abs(a.charAt(i)-b.charAt(i));
        return 4*d/a.length();
    }
    private static int distance(int[] p,int x,int y,String target,int limit){
        int d=0,index=0;
        for(int j=-8;j<=8;j+=2)for(int i=-8;i<=8;i+=2){
            int k=(y+j)*320+x+i;
            for(int shift=0;shift<24;shift+=8){
                int c=((p[k]>>shift&255)+(p[k+1]>>shift&255)+(p[k+320]>>shift&255)+(p[k+321]>>shift&255))/4;
                d+=Math.abs(33+c/4-target.charAt(index++));
            }
            if(4*d>=limit*243)return limit;
        }
        return 4*d/243;
    }
    static int find(int[] p,String target){
        if(target.length()!=243)return -1;
        int best=30,pos=-1;
        for(int y:new int[]{70,112,130})for(int x=53;x<307;x++){
            for(int dy=-4;dy<=4;dy+=2){
                int yy=y+dy;
                if(yy<10||yy>169)continue;
                int score=distance(p,x,yy,target,best);
                if(score<best){best=score;pos=yy*320+x;}
            }
        }
        return pos;
    }
    private static boolean isOnlineGreen(int c){
        int r=c>>16&255, g=c>>8&255, b=c&255;
        return g>145 && r<115 && b<145 && (g-r)>45;
    }
    static java.util.List<Integer> findOnlineFriends(int[] p){
        // Strict Friends-row band + small-dot filter so Recommended game thumbnails
        // (e.g. green grass/trees) are never mistaken for a friend's online status dot.
        boolean ban = hasBanner(p);
        int yMin = ban ? 114 : 72;
        int yMax = ban ? 142 : 100;
        java.util.List<Integer> out = new java.util.ArrayList<>();
        for(int y=yMin;y<=yMax;y++)for(int x=78;x<=304;x++){
            if(isOnlineGreen(p[y*320+x])){
                if(isOnlineGreen(p[Math.min(179,y+7)*320+x])
                        || isOnlineGreen(p[Math.max(0,y-7)*320+x])
                        || isOnlineGreen(p[y*320+Math.min(319,x+7)])
                        || isOnlineGreen(p[y*320+Math.max(0,x-7)])) continue;
                int ax=Math.max(54,Math.min(304,x-10));
                int ay=Math.max(55,Math.min(148,y-12));
                boolean dup=false;
                for(int prev:out){
                    int px=prev%320, py=prev/320;
                    if(Math.abs(px-ax)<20 && Math.abs(py-ay)<24){dup=true;break;}
                }
                if(!dup) out.add(ay*320+ax);
            }
        }
        return out;
    }
    static int findOnlineFriend(int[] p){
        java.util.List<Integer> list = findOnlineFriends(p);
        return list.isEmpty() ? -1 : list.get(0);
    }
    static java.util.List<Integer> findSearchResults(int[] p){
        // Return exact Roblox relevance-ordered Row 1 cards (Card #1 is the exact @username match).
        // Never scan avatar bodies for green pixels (green avatars like pannpanns2 cause false hits).
        java.util.List<Integer> out = new java.util.ArrayList<>();
        out.add(49*320+39);
        out.add(49*320+91);
        out.add(49*320+144);
        return out;
    }
}