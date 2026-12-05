package org.petero.droidfish.gamelogic;
public class StudyProbe {
 static long perft(Position p,int d){if(d==0)return 1;long n=0;for(Move m:new MoveGen().legalMoves(p)){UndoInfo u=new UndoInfo();p.makeMove(m,u);n+=perft(p,d-1);p.unMakeMove(m,u);}return n;}
 public static void main(String[] args)throws Exception{
  String[] fens={TextIO.startPosFEN,"r3k2r/p1ppqpb1/bn2pnp1/3PN3/1p2P3/2N2Q1p/PPPBBPPP/R3K2R w KQkq - 0 1","8/2p5/3p4/KP5r/1R3p1k/8/4P1P1/8 w - - 0 1"};
  int[] depths={4,3,3};long[] expect={197281,97862,2812};
  for(int i=0;i<fens.length;i++){Position p=TextIO.readFEN(fens[i]);String before=TextIO.toFEN(p);long hash=p.zobristHash();long n=perft(p,depths[i]);if(n!=expect[i]||!before.equals(TextIO.toFEN(p))||hash!=p.zobristHash())throw new AssertionError("perft "+i+" got "+n);System.out.println("PASS perft["+i+"] depth="+depths[i]+" nodes="+n+" state_restored=true");}
  TimeControlData d=new TimeControlData();d.setTimeControl(300000,60,0);TimeControl c=new TimeControl();c.setTimeControl(d);c.setCurrentMove(60,true,10000,10000);int remaining=c.moveMade(1000,true);System.out.println("QuickPlay move60 initial_remaining=10000 resulting_remaining="+remaining+" movesToTC="+c.getMovesToTC(true));
  c.setCurrentMove(1,true,300000,300000);c.startTimer(100000);System.out.println("Wall_clock_backward_60s initial_remaining=300000 resulting_remaining="+c.getRemainingTime(true,40000));
 }
}