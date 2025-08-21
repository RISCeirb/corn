/*
 * File: cache.scala                                                           *
 * Created Date: 2023-02-25 04:11:31 pm                                        *
 * Author: Mathieu Escouteloup                                                 *
 * -----                                                                       *
 * Last Modified: 2025-08-20 03:24:38 pm                                       *
 * Modified By: Mathieu Escouteloup                                            *
 * -----                                                                       *
 * License: See LICENSE.md                                                     *
 * Copyright (c) 2025 HerdWare                                                 *
 * -----                                                                       *
 * Description:                                                                *
 */


package herd.mem.corn

import chisel3._
import chisel3.util._
import scala.math._

import herd.common.gen._
import herd.common.mem.replace._
import herd.mem.corn.{AccessIO}

class Cache(p: CornParams) extends Module {
  require((p.nLine == 1 || (p.slctPolicy != "Direct")), "Only 1 line by set is possible with direct mapping.")
  val io = IO(new Bundle {
    val b_acc = new AccessIO(p)
    val i_rep = Input(new EndBus(p))
    
    val b_read = new ReadIO(p)
    val b_write = new WriteIO(p)

    val o_sim = if (p.isSim) Some(Output(new CacheSimBus(p))) else None
  })

  // ******************************
  //            CONTROL
  // ******************************
  val init_line = Wire(Vec(p.nSet, Vec(p.nLine, new LineBus(p))))

  for (s <- 0 until p.nSet) {
    for (l <- 0 until p.nLine) {
      init_line(s)(l) := DontCare
      init_line(s)(l).valid := false.B
    }
  }

  val r_line = RegInit(init_line)

  // ------------------------------
  //              HIT
  // ------------------------------
  val w_hit_av = Wire(Bool())
  val w_hit_line = Wire(UInt(log2Ceil(p.nLine).W))

  w_hit_av := false.B
  w_hit_line := DontCare

  for (l <- 0 until p.nLine) {
    when (r_line(io.b_acc.addr.index)(l).valid & (r_line(io.b_acc.addr.index)(l).tag === io.b_acc.addr.tag)) {
      w_hit_av := true.B
      w_hit_line := l.U
    }    
  }

  // ------------------------------
  //            REPLACE
  // ------------------------------
  val w_rep_line = Wire(UInt(log2Ceil(p.nLine).W))

  val m_pol = Seq.tabulate(p.nSet) { s =>
    p.slctPolicy match {
      case "LRU"      => Module(new LruPolicy(1, p.nLine))
      case "BitPLRU"  => Module(new BitPLruPolicy(1, p.nLine))
      case "Direct"   => Module(new DirectPolicy(1, p.nLine))
      case "PDirect"  => Module(new PDirectPolicy(1, p.nLine))
      case _          => Module(new BitPLruPolicy(1, p.nLine))
    }
  }

  for (s <- 0 until p.nSet) {
    for (l <- 0 until p.nLine) {
      m_pol(s).io.b_line(l).av := true.B
      m_pol(s).io.b_line(l).flush := false.B
    }

    m_pol(s).io.b_acc(0).valid := io.b_acc.valid & (s.U === io.b_acc.addr.index) & w_hit_av
    m_pol(s).io.b_acc(0).line := w_hit_line

    m_pol(s).io.b_rep.valid := io.b_acc.valid & (s.U === io.b_acc.addr.index) & ~w_hit_av
    m_pol(s).io.b_rep.fixed := DontCare
  }

  w_rep_line := DontCare
  for (s <- 0 until p.nSet) {
    when (s.U === io.b_acc.addr.index) {
      w_rep_line := m_pol(s).io.b_rep.line
    }
  }

//  // ------------------------------
//  //              MISS
//  // ------------------------------
//  when (io.b_acc.valid & ~w_hit_av) {
//    r_line(io.b_acc.addr.index)(w_rep_line).tag := io.b_acc.addr.tag
//  }

  // ------------------------------
  //             VALID
  // ------------------------------
  when (io.i_rep.valid) {
    r_line(io.i_rep.index)(io.i_rep.line).valid := true.B
    r_line(io.i_rep.index)(io.i_rep.line).tag := io.i_rep.tag
  }

  // ------------------------------
  //             ACCESS
  // ------------------------------
  io.b_acc.ready := true.B
  io.b_acc.hit := w_hit_av
  io.b_acc.line := Mux(w_hit_av, w_hit_line, w_rep_line)

  // ******************************
  //              DATA
  // ******************************
  val m_data = SyncReadMem(p.nSet * p.nLine * p.nData, Vec(p.nDataByte, UInt(8.W)))
  
  // ------------------------------
  //              READ
  // ------------------------------
  val r_roffset = Reg(UInt(log2Ceil(p.nDataByte).W))
  val r_rmask = Reg(UInt(p.nDataByte.W))

  val w_rdata = Wire(Vec(p.nDataByte, UInt(8.W)))
  val w_roffset_shift = Wire(UInt((log2Ceil(p.nDataByte) + 3).W))
  val w_rdata_shift = Wire(UInt((p.nDataByte * 8).W))
  val w_rdata_format = Wire(Vec(p.nDataByte, UInt(8.W)))

  r_roffset := io.b_read.addr.doffset
  r_rmask := io.b_read.mask

  w_rdata := m_data.read(Cat(io.b_read.addr.index, io.b_read.addr.line, io.b_read.addr.dslct))
  w_roffset_shift := (r_roffset << 3.U)
  w_rdata_shift := (w_rdata.asUInt >> w_roffset_shift)
  for (db <- 0 until p.nDataByte) {
    w_rdata_format(db) := Mux(r_rmask(db), w_rdata_shift((db + 1) * 8 - 1, db * 8), 0.U)
  }   

  io.b_read.ready := true.B
  io.b_read.data := w_rdata_format.asUInt

  // ------------------------------
  //             WRITE
  // ------------------------------
  val w_wmask_shift = Wire(UInt(p.nDataByte.W))
  val w_woffset_shift = Wire(UInt((log2Ceil(p.nDataByte) + 3).W))
  val w_wdata_shift = Wire(UInt((p.nDataByte * 8).W))

  val w_wmask = Wire(Vec(p.nDataByte, Bool()))
  val w_wdata = Wire(Vec(p.nDataByte, UInt(8.W)))

  w_wmask_shift := (io.b_write.mask << io.b_write.addr.doffset)
  w_woffset_shift := (io.b_write.addr.doffset << 3.U)
  w_wdata_shift := (io.b_write.data << w_woffset_shift)

  for (db <- 0 until p.nDataByte) {
    w_wmask(db) := io.b_write.valid & w_wmask_shift(db)
    w_wdata(db) := Mux(w_wmask_shift(db), w_wdata_shift((db + 1) * 8 - 1, db * 8), 0.U)
  } 

  m_data.write(Cat(io.b_write.addr.index, io.b_write.addr.line, io.b_write.addr.dslct), w_wdata, w_wmask)

  io.b_write.ready := true.B

  // ******************************
  //           SIMULATION
  // ******************************
  if (p.isSim) {
    val w_line = Wire(Vec((p.nSet * p.nLine), Vec(p.nData, Vec(p.nDataByte, UInt(8.W)))))

    for (sl <- 0 until (p.nSet * p.nLine)) {
      for (d <- 0 until p.nData) {
        w_line(sl)(d) := m_data(sl * p.nData + d)
      }
    }

    for (s <- 0 until p.nSet) {
      for (l <- 0 until p.nLine) {
        io.o_sim.get.valid(s)(l) := r_line(s)(l).valid
        io.o_sim.get.addr(s)(l) := Cat(r_line(s)(l).tag, s.U(p.nIndexBit.W), 0.U(p.nOffsetBit.W))
        io.o_sim.get.tag(s)(l) := r_line(s)(l).tag
        io.o_sim.get.line(s)(l) := w_line(s * p.nLine + l).asUInt
      }
    }
    
    dontTouch(io.o_sim.get)
  }
}

object Cache extends App {
  _root_.circt.stage.ChiselStage.emitSystemVerilog(
    new Cache(CornConfig.Default),
    firtoolOpts = Array.concat(
      Array(
        "--disable-all-randomization",
        "--strip-debug-info",
        "--split-verilog"
      ),
      args
    )      
  )
}