/*
 * File: prev.scala                                                            *
 * Created Date: 2023-02-25 04:11:31 pm                                        *
 * Author: Mathieu Escouteloup                                                 *
 * -----                                                                       *
 * Last Modified: 2025-09-12 04:50:02 pm                                       *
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
import herd.common.mem.milk._

class PrevFSM(p: CornParams) extends ChiselEnum {
  val s0HIT, s1MISS = Value
}

class Prev(p: CornParams) extends Module {
  val f_fsm = new PrevFSM(p)

  val io = IO(new Bundle {
    val i_en = Input(Vec(p.nHart, Bool()))

    val b_prev = Flipped(new MilkIO(p.pPrevBus(0)))

    val i_rep = Input(Bool())
    val b_acc = Flipped(new AccessIO(p))

    val b_next = new GenRVIO(p.pGen, new NextCtrlBus(p), UInt(0.W))

    val b_read = Flipped(new ReadIO(p))
    val b_write = if (!p.readOnly) Some(Flipped(new WriteIO(p))) else None

    val b_rthrough = Flipped(new GenRVIO(p.pGen, UInt(0.W), UInt(p.nDataBit.W)))
    val b_wthrough = if (!p.readOnly) Some(new GenRVIO(p.pGen, UInt(0.W), UInt(p.nDataBit.W))) else None
  })

  val init_rsv = Wire(Vec(p.nHart, new ReserveBus(p)))

  for (h <- 0 until p.nHart) {
    init_rsv(h) := DontCare
    init_rsv(h).valid := false.B
  }

  val r_fsm = RegInit(f_fsm.s0HIT)
  val r_rsv = if (p.useRsv) Some(RegInit(init_rsv)) else None

  val w_wait_reg = Wire(Bool())
  val w_wait_next = Wire(Bool())
  val w_wait_ack = Wire(Bool())
  val w_wait_rthrough = Wire(Bool())
  val w_wait_wthrough = Wire(Bool())

  // ******************************
  //              REQ
  // ******************************
  val w_req = Wire(new GenVBus(p.pGen, new PrevCtrlBus(p), UInt(0.W)))

  // ------------------------------
  //              PREV
  // ------------------------------
  val m_req = Module(new MilkReqInBack(p.pPrevBus(0), p.useFsmReg, true))

  m_req.io.b_port <> io.b_prev.req

  if (!p.readOnly) {
    m_req.io.b_out.ready := (r_fsm === f_fsm.s0HIT) & io.b_acc.hit & ~w_wait_reg & (~w_wait_next | (~w_req.ctrl.get.cache & ~m_req.io.b_out.ctrl.get.wa))
  } else {
    m_req.io.b_out.ready := (r_fsm === f_fsm.s0HIT) & io.b_acc.hit & ~w_wait_reg & (~w_wait_next | ~w_req.ctrl.get.cache)
  }

  w_req.valid := m_req.io.b_out.valid
  w_req.exec := m_req.io.b_out.exec
  w_req.ctrl.get.cache := io.i_en(w_req.exec.hart)
  w_req.ctrl.get.addr.tag := m_req.io.b_out.ctrl.get.addr(p.nAddrBit - 1, p.nAddrBit - p.nTagBit)
  w_req.ctrl.get.addr.index := m_req.io.b_out.ctrl.get.addr(p.nAddrBit - p.nTagBit - 1, p.nAddrBit - p.nTagBit - p.nIndexBit)
  w_req.ctrl.get.addr.dslct := m_req.io.b_out.ctrl.get.addr(p.nDSlctBit + p.nDOffsetBit - 1, p.nDOffsetBit)
  w_req.ctrl.get.addr.doffset := m_req.io.b_out.ctrl.get.addr(p.nDOffsetBit - 1, 0)
  w_req.ctrl.get.addr.line := DontCare
  w_req.ctrl.get.op.op := m_req.io.b_out.ctrl.get.op
  if (p.useAmo) w_req.ctrl.get.op.amo.get := m_req.io.b_out.ctrl.get.amo.get
  if (p.useRsv) w_req.ctrl.get.op.rsv.get := false.B
  w_req.ctrl.get.op.size := m_req.io.b_out.ctrl.get.size
  w_req.ctrl.get.op.mask := SIZE.toMask(p.nDataByte, m_req.io.b_out.ctrl.get.size)

  // ------------------------------
  //              FSM
  // ------------------------------
  io.b_acc.valid := (r_fsm === f_fsm.s0HIT) & w_req.valid & w_req.ctrl.get.cache
  io.b_acc.addr := w_req.ctrl.get.addr

  switch (r_fsm) {
    is (f_fsm.s0HIT) {
      when (w_req.valid & w_req.ctrl.get.cache & ~io.b_acc.hit & ~w_wait_next) {
        r_fsm := f_fsm.s1MISS
      }
    }

    is (f_fsm.s1MISS) {
      when (io.i_rep) {
        r_fsm := f_fsm.s0HIT
      }
    }
  }

  // ------------------------------
  //            RESERVE
  // ------------------------------
  if (p.useRsv) {
    for (h <- 0 until p.nHart) {
      when ((r_fsm === f_fsm.s0HIT) & w_req.valid & w_req.ctrl.get.cache & io.b_acc.hit & ~w_wait_reg & ~w_wait_next & (h.U === w_req.exec.hart)) {
        when (w_req.ctrl.get.op.op === OP.LR) {
          r_rsv.get(h).valid := true.B
          r_rsv.get(h).size := w_req.ctrl.get.op.size
          r_rsv.get(h).addr := Cat(w_req.ctrl.get.addr.tag, w_req.ctrl.get.addr.index, w_req.ctrl.get.addr.dslct, 0.U(p.nDOffsetBit.W))
        }.elsewhen (w_req.ctrl.get.op.op === OP.SC) {
          r_rsv.get(h).valid := false.B
          w_req.ctrl.get.op.rsv.get := r_rsv.get(h).valid & (r_rsv.get(h).addr === Cat(w_req.ctrl.get.addr.tag, w_req.ctrl.get.addr.index, w_req.ctrl.get.addr.dslct, 0.U(p.nDOffsetBit.W)))
        }.elsewhen (w_req.ctrl.get.op.wa) {
          r_rsv.get(h).valid := r_rsv.get(h).valid & (r_rsv.get(h).addr =/= Cat(w_req.ctrl.get.addr.tag, w_req.ctrl.get.addr.index, w_req.ctrl.get.addr.dslct, 0.U(p.nDOffsetBit.W)))
        }
      }      
    }
  }

  // ------------------------------
  //              NEXT
  // ------------------------------
  val m_next = Module(new GenReg(p.pGen, new NextCtrlBus(p), UInt(0.W), false, false, false, true, true))

  w_wait_next := ~m_next.io.b_in.ready

  m_next.io.i_flush := 0.U.asTypeOf(m_next.io.i_flush)

  if (!p.readOnly) {
    m_next.io.b_in.valid := (r_fsm === f_fsm.s0HIT) & w_req.valid & (~io.b_acc.hit | ~w_req.ctrl.get.cache | (io.b_acc.hit & ~w_wait_reg & w_req.ctrl.get.op.wa))
  } else {
    m_next.io.b_in.valid := (r_fsm === f_fsm.s0HIT) & w_req.valid & (~io.b_acc.hit | ~w_req.ctrl.get.cache)
  }
  m_next.io.b_in.exec := w_req.exec
  m_next.io.b_in.ctrl.get.cache := w_req.ctrl.get.cache
  m_next.io.b_in.ctrl.get.addr := w_req.ctrl.get.addr
  m_next.io.b_in.ctrl.get.addr.line := io.b_acc.line
  m_next.io.b_in.ctrl.get.op := w_req.ctrl.get.op
  when (w_req.ctrl.get.cache) {
    when (~io.b_acc.hit) {
      m_next.io.b_in.ctrl.get.op.op := OP.R
      m_next.io.b_in.ctrl.get.op.size := SIZE.toSize(p.nDataByte).U
      m_next.io.b_in.ctrl.get.rep := true.B
    }.otherwise {
      m_next.io.b_in.ctrl.get.op.op := OP.W
      m_next.io.b_in.ctrl.get.op.size := w_req.ctrl.get.op.size
      m_next.io.b_in.ctrl.get.rep := false.B
    }
  }.otherwise {
    if (p.useAmo) {
      m_next.io.b_in.ctrl.get.op.op := Mux(w_req.ctrl.get.op.a, OP.R, w_req.ctrl.get.op.op)
    }
    m_next.io.b_in.ctrl.get.rep := false.B
  }
  m_next.io.b_in.ctrl.get.end := false.B

  io.b_next <> m_next.io.b_out

  // ------------------------------
  //            REGISTER
  // ------------------------------
  val m_rdata = Module(new GenReg(p.pGen, UInt(0.W), UInt(p.nDataBit.W), false, false, false, false, true))
  val m_reg = Module(new GenReg(p.pGen, new PrevCtrlBus(p), UInt(0.W), false, false, false, true, true))

  val w_ack = Wire(new GenVBus(p.pGen, new PrevCtrlBus(p), UInt(p.nDataBit.W)))

  // Register
  w_wait_reg := ~m_reg.io.b_in.ready

  m_reg.io.i_flush := 0.U.asTypeOf(m_reg.io.i_flush)

  if (!p.readOnly) {
    m_reg.io.b_in.valid := (r_fsm === f_fsm.s0HIT) & w_req.valid & io.b_acc.hit & (~w_wait_next | (~w_req.ctrl.get.cache & ~m_req.io.b_out.ctrl.get.wa))
  } else {
    m_reg.io.b_in.valid := (r_fsm === f_fsm.s0HIT) & w_req.valid & io.b_acc.hit & (~w_wait_next | ~w_req.ctrl.get.cache)
  }
  m_reg.io.b_in.exec := w_req.exec
  m_reg.io.b_in.ctrl.get := w_req.ctrl.get
  m_reg.io.b_in.ctrl.get.addr.line := io.b_acc.line

  m_reg.io.b_out.ready := ~(w_wait_ack | w_wait_wthrough)

  // Read cache / Save in register if locked
  io.b_read.valid := true.B
  io.b_read.addr := w_req.ctrl.get.addr
  io.b_read.addr.line := io.b_acc.line
  io.b_read.mask := w_req.ctrl.get.op.mask

  m_rdata.io.i_flush := 0.U.asTypeOf(m_rdata.io.i_flush)

  m_rdata.io.b_in.valid := m_reg.io.b_out.valid & m_reg.io.b_out.ctrl.get.cache & (w_wait_ack | w_wait_wthrough)
  m_rdata.io.b_in.exec := m_reg.io.b_out.exec
  m_rdata.io.b_in.data.get := io.b_read.data

  // Bus
  w_ack.valid := m_reg.io.b_out.valid
  w_ack.exec := m_reg.io.b_out.exec
  w_ack.ctrl.get := m_reg.io.b_out.ctrl.get
  w_ack.data.get := Mux(m_rdata.io.b_out.valid, m_rdata.io.b_out.data.get, io.b_read.data)

  // ******************************
  //              ACK
  // ******************************
  val m_wport = if (!p.readOnly) Some(Module(new MilkDataInBack(p.pPrevBus(0), false, true))) else None

  val m_alu = if (!p.readOnly && p.useAmo) Some(Module(new Alu(p.pPrevBus(0)))) else None

  val r_rport = RegInit(true.B)

  val w_rdata = Wire(UInt(p.nDataBit.W))
  val w_wdata = Wire(UInt(p.nDataBit.W))

  if (!p.readOnly) {
    if (p.useAmo) {
      w_wait_ack := (w_ack.ctrl.get.op.ra & ~io.b_prev.read.ready & r_rport) | (w_ack.ctrl.get.op.wa & ~m_wport.get.io.b_out.valid)
    } else {
      w_wait_ack := (w_ack.ctrl.get.op.ra & ~io.b_prev.read.ready) | (w_ack.ctrl.get.op.wa & ~m_wport.get.io.b_out.valid)
    }
  } else {
    w_wait_ack := w_ack.ctrl.get.op.ra & ~io.b_prev.read.ready
  }

  // ------------------------------
  //              PREV
  // ------------------------------
  // Read: Data
  m_rdata.io.b_out.ready := w_ack.ctrl.get.cache & ~(w_wait_ack | w_wait_wthrough)

  w_wait_rthrough := ~w_ack.ctrl.get.cache & w_ack.ctrl.get.op.ra & ~io.b_rthrough.valid
  io.b_rthrough.ready := ~w_ack.ctrl.get.cache & ~w_wait_ack

  when (w_ack.ctrl.get.cache) {
    if (p.useRsv) {
      w_rdata := Mux(w_ack.ctrl.get.op.sc, ~w_ack.ctrl.get.op.rsv.get, w_ack.data.get)
    } else {
      w_rdata := w_ack.data.get
    }
  }.otherwise {
    w_rdata := io.b_rthrough.data.get
  }

  // Read: Prev
  if (p.useRsv || p.useAmo) {
    io.b_prev.read.valid := w_ack.valid & w_ack.ctrl.get.op.ra & ~w_wait_rthrough & r_rport
  } else {
    io.b_prev.read.valid := w_ack.valid & w_ack.ctrl.get.op.ra & ~w_wait_rthrough
  }
  io.b_prev.read.exec := w_ack.exec
  io.b_prev.read.data := w_rdata

  if (p.useRsv || p.useAmo) {
    when (w_ack.valid & w_ack.ctrl.get.cache & w_ack.ctrl.get.op.a) {
      when (r_rport) {
        r_rport := ~io.b_prev.read.ready | m_wport.get.io.b_out.valid
      }.otherwise {
        r_rport := m_wport.get.io.b_out.valid
      }
    }
  }

  // Write
  if (!p.readOnly) {
    m_wport.get.io.b_port <> io.b_prev.write

    m_wport.get.io.b_out.ready := w_ack.valid & (w_ack.ctrl.get.op.wa | w_ack.ctrl.get.op.sc) & ~w_wait_wthrough
  } else {
    io.b_prev.write.ready := true.B
  }

  // ------------------------------
  //              ALU
  // ------------------------------
  if (!p.readOnly && p.useAmo) {
    m_alu.get.io.b_req.valid := w_ack.valid & w_ack.ctrl.get.op.a
    m_alu.get.io.b_req.exec := w_ack.exec
    m_alu.get.io.b_req.ctrl.get := w_ack.ctrl.get.op.amo.get
    m_alu.get.io.b_req.data.get(0) := m_wport.get.io.b_out.data.get
    m_alu.get.io.b_req.data.get(1) := w_ack.data.get
    m_alu.get.io.b_ack.ready := true.B

    w_wdata := Mux(w_ack.ctrl.get.op.a, m_alu.get.io.b_ack.data.get, m_wport.get.io.b_out.data.get)
  } else if (!p.readOnly) {
    w_wdata := m_wport.get.io.b_out.data.get
  } else {
    w_wdata := DontCare
  }

  // ------------------------------
  //             WRITE
  // ------------------------------
  if (!p.readOnly) {
    w_wait_wthrough := w_ack.ctrl.get.op.wa & ~io.b_wthrough.get.ready

    io.b_write.get.valid := w_ack.valid & w_ack.ctrl.get.cache & w_ack.ctrl.get.op.wa & ~w_wait_wthrough & ~w_wait_ack
    io.b_write.get.addr := w_ack.ctrl.get.addr
    io.b_write.get.mask := w_ack.ctrl.get.op.mask
    io.b_write.get.data := w_wdata

    io.b_wthrough.get.valid := w_ack.valid & w_ack.ctrl.get.op.wa & ~w_wait_ack
    io.b_wthrough.get.exec := w_ack.exec
    io.b_wthrough.get.data.get := w_wdata
  } else {
    w_wait_wthrough := false.B
  }

  // ******************************
  //           SIMULATION
  // ******************************
  if (p.isSim) {
    dontTouch(io.b_prev)
    dontTouch(m_req.io.b_out)
    if (p.useRsv) {
      dontTouch(r_rsv.get)
    }
    dontTouch(m_reg.io.b_out)

    // ------------------------------
    //              T4M
    // ------------------------------
    w_req.ctrl.get.t4m.get.addr := m_req.io.b_out.ctrl.get.addr
    w_req.ctrl.get.t4m.get.op := m_req.io.b_out.ctrl.get.op

    m_next.io.b_in.ctrl.get.t4m.get := w_req.ctrl.get.t4m.get

    dontTouch(m_reg.io.b_out.ctrl.get.t4m.get)
  }
}

object Prev extends App {
  _root_.circt.stage.ChiselStage.emitSystemVerilog(
    new Prev(CornConfig.Default),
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