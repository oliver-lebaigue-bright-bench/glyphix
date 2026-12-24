package com.glyphix.app.logic.worlds;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Procedural projected 3D geometry. No textures, network data, lights or audio source. */
public final class WorldGeometry {
    public enum Scene { ORBITAL, TERRAIN, PRISM }
    private static final int MAX_SEGMENTS=160;
    public static final class Point {
        public final float x,y;
        private Point(float x,float y) { this.x=bound(x); this.y=bound(y); }
        private float bound(float v) { return Float.isFinite(v) ? Math.max(.06f,Math.min(.94f,v)) : .5f; }
    }
    public static final class Segment {
        public final Point from,to;
        public final int layer;
        private Segment(Point from,Point to,int layer) {this.from=from;this.to=to;this.layer=layer;}
    }
    private WorldGeometry() {}
    public static List<Segment> build(Scene scene, WorldMotion.Frame frame) {
        if(scene==null || frame==null) return Collections.emptyList();
        ArrayList<Segment> path=new ArrayList<>(MAX_SEGMENTS);
        switch(scene){
            case ORBITAL: orbital(path,frame); break;
            case TERRAIN: terrain(path,frame); break;
            case PRISM: prism(path,frame); break;
        }
        return Collections.unmodifiableList(path);
    }
    // Perspective projection: objects farther away are smaller; camera faces +Z.
    private static Point project(double x,double y,double z,float pan) {
        double scale=.31/(1.65+z*.35);
        return new Point((float)(.5+x*scale+pan*.15), (float)(.50-y*scale));
    }
    private static void segment(List<Segment> list,Point a,Point b,int layer) {
        if(list.size()<MAX_SEGMENTS) list.add(new Segment(a,b,layer));
    }
    private static Point orbit(double angle,double radius,double tilt,double turn,float pan) {
        double x=radius*Math.cos(angle), y=radius*Math.sin(angle);
        double yp=y*Math.cos(tilt), zp=y*Math.sin(tilt);
        return project(x*Math.cos(turn)+zp*Math.sin(turn),yp,zp*Math.cos(turn)-x*Math.sin(turn),pan);
    }
    private static void orbital(List<Segment> lines,WorldMotion.Frame f) {
        for(int ring=0;ring<3;ring++){
            double radius=.68+ring*.35+f.band(ring*2)*.24;
            double tilt=.55+(ring-1)*.52;
            double turn=(ring-1)*.47;
            for(int i=0;i<40;i++) {
                double a=(2*Math.PI*i)/40,b=(2*Math.PI*(i+1))/40;
                segment(lines,orbit(a,radius,tilt,turn,f.pan()),orbit(b,radius,tilt,turn,f.pan()),ring);
            }
        }
        // Fixed small planet silhouette; changing envelope never changes luminance.
        Point center=project(0,0,0,f.pan());
        segment(lines,new Point(center.x-.055f,center.y),new Point(center.x+.055f,center.y),1);
        segment(lines,new Point(center.x,center.y-.055f),new Point(center.x,center.y+.055f),1);
    }
    private static void terrain(List<Segment> lines,WorldMotion.Frame f) {
        Point[][] grid=new Point[8][9];
        for(int row=0;row<8;row++){
            double z=row*.63-.5;
            for(int col=0;col<9;col++){
                double x=(col-4)*.37;
                double base=Math.sin(col*1.1+row*.43)*.19;
                double crest=f.band(Math.min(col,7))*.40;
                // Far rows converge near the horizon: a projected continuous mesh.
                grid[row][col]=project(x,-.95+base+crest+row*.13,z,f.pan());
            }
        }
        for(int row=0;row<8;row++)for(int col=0;col<9;col++){
            if(col<8)segment(lines,grid[row][col],grid[row][col+1],row%3);
            if(row<7)segment(lines,grid[row][col],grid[row+1][col],row%3);
        }
    }
    private static void prism(List<Segment> lines,WorldMotion.Frame f) {
        Point[][] ring=new Point[3][6];
        for(int i=0;i<3;i++)for(int j=0;j<6;j++){
            double a=2*Math.PI*j/6+Math.PI/6;
            double radius=(i==1?1.12:.64)+f.band(j)*.25;
            double x=Math.cos(a)*radius,z=Math.sin(a)*radius;
            double y=(1-i)*1.0;
            ring[i][j]=project(x,y,z,f.pan());
        }
        for(int i=0;i<3;i++)for(int j=0;j<6;j++){
            segment(lines,ring[i][j],ring[i][(j+1)%6],i);
            if(i<2)segment(lines,ring[i][j],ring[i+1][j],i);
        }
        Point tip=project(0,1.52,0,f.pan()),base=project(0,-1.52,0,f.pan());
        for(int j=0;j<6;j++){
            segment(lines,tip,ring[0][j],0);segment(lines,base,ring[2][j],2);
        }
    }
}
