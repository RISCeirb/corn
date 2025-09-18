/*
 * File: next.scala                                                            *
 * Created Date: 2023-02-25 04:11:31 pm                                        *
 * Author: Mathieu Escouteloup                                                 *
 * -----                                                                       *
 * Last Modified: 2025-09-12 04:49:55 pm                                       *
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


class Next(p: CornParams) extends Module {
  val io = IO(new Bundle {
    val b_in = Flipped(new GenRVIO(p.pGen, new NextCtrlBus(p), UInt(0.W)))

    val b_next = new MilkIO(p.pNextBus)

    val b_rthrough = new GenRVIO(p.pGen, UInt(0.W), UInt(p.nDataBit.W))
    val b_wthrough = if (!p.readOnly) Some(Flipped(new GenRVIO(p.pGen, UInt(0.W), UInt(p.nDataBit.W)))) else None
    val o_rep = Output(new EndBus(p))
    val b_write = Flipped(new WriteIO(p))
  })

  val m_buf = Module(new GenFifo(p.pGen, new NextCtrlBus(p), UInt(0.W), 4, p.nNextBufferDepth, 1, 1, false))
  val m_rthrough = Module(new GenFifo(p.pGen, UInt(0.W), UInt(p.nDataBit.W),4, p.nThroughBufferDepth, 1, 1, false))
  val m_wthrough = if (!p.readOnly) Some(Module(new GenFifo(p.pGen, UInt(0.W), UInt(p.nDataBit.W),4, p.nThroughBufferDepth, 1, 1, false))) else None

  // ******************************
  //              REQ
  // ******************************
  val r_dslct = RegInit(0.U(p.nDSlctBit.W))

  // ------------------------------
  //              FSM
  // ------------------------------
  io.b_in.ready := io.b_next.req.ready & m_buf.io.b_in(0).ready & (~io.b_in.ctrl.get.rep | r_dslct === (p.nData - 1).U(p.nDSlctBit.W))
  
  when (io.b_in.ctrl.get.rep) {
    when (io.b_in.valid & io.b_next.req.ready & m_buf.io.b_in(0).ready) {
      when (r_dslct === (p.nData - 1).U(p.nDSlctBit.W)) {
        r_dslct := 0.U
      }.otherwise {
        r_dslct := r_dslct + 1.U
      }
    }
  }.otherwise {
    r_dslct := 0.U
  }

  // ------------------------------
  //              NEXT
  // ------------------------------
  io.b_next.req.valid := io.b_in.valid & m_buf.io.b_in(0).ready
  io.b_next.req.exec := io.b_in.exec
  io.b_next.req.ctrl.op := io.b_in.ctrl.get.op.op
  io.b_next.req.ctrl.size := io.b_in.ctrl.get.op.size
  when (io.b_in.ctrl.get.rep) {
    io.b_next.req.ctrl.addr := Cat(io.b_in.ctrl.get.addr.tag, io.b_in.ctrl.get.addr.index, r_dslct, 0.U(p.nDOffsetBit.W))
  }.otherwise {
    io.b_next.req.ctrl.addr := Cat(io.b_in.ctrl.get.addr.tag, io.b_in.ctrl.get.addr.index, io.b_in.ctrl.get.addr.dslct, io.b_in.ctrl.get.addr.doffset)
  }
  io.b_next.req.ctrl.cache := true.B

  // ------------------------------
  //             BUFFER
  // ------------------------------
  m_buf.io.i_flush := 0.U.asTypeOf(m_buf.io.i_flush)

  m_buf.io.b_in(0).valid := io.b_in.valid & io.b_next.req.ready
  m_buf.io.b_in(0).exec := io.b_in.exec
  m_buf.io.b_in(0).ctrl.get := io.b_in.ctrl.get
  when (io.b_in.ctrl.get.rep) {
    m_buf.io.b_in(0).ctrl.get.addr.dslct := r_dslct
    m_buf.io.b_in(0).ctrl.get.addr.doffset := 0.U
  }
  m_buf.io.b_in(0).ctrl.get.end := io.b_in.ctrl.get.rep & (r_dslct === (p.nData - 1).U(p.nDSlctBit.W))

  // ******************************
  //              ACK
  // ******************************
  // ------------------------------
  //             BUFFER
  // ------------------------------
  if (!p.readOnly) {
    m_buf.io.b_out(0).ready := ((m_buf.io.b_out(0).ctrl.get.rep | (~m_buf.io.b_out(0).ctrl.get.cache & m_buf.io.b_out(0).ctrl.get.op.ra & m_rthrough.io.b_in(0).ready)) & io.b_next.read.valid) | (m_buf.io.b_out(0).ctrl.get.op.wa & io.b_next.write.ready & m_wthrough.get.io.b_out(0).valid)
  } else {
    m_buf.io.b_out(0).ready := ((m_buf.io.b_out(0).ctrl.get.rep | (~m_buf.io.b_out(0).ctrl.get.cache & m_buf.io.b_out(0).ctrl.get.op.ra & m_rthrough.io.b_in(0).ready)) & io.b_next.read.valid)
  }

  // ------------------------------
  //         REPLACE / READ
  // ------------------------------
  io.b_next.read.ready := m_buf.io.b_out(0).valid & (m_buf.io.b_out(0).ctrl.get.rep | (~m_buf.io.b_out(0).ctrl.get.cache & m_buf.io.b_out(0).ctrl.get.op.ra & m_rthrough.io.b_in(0).ready))

  io.b_write.valid := m_buf.io.b_out(0).valid & m_buf.io.b_out(0).ctrl.get.rep & io.b_next.read.valid
  io.b_write.addr := m_buf.io.b_out(0).ctrl.get.addr
  io.b_write.mask := SIZE.toMask(p.nDataByte, SIZE.toSize(p.nDataByte).U)
  io.b_write.data := io.b_next.read.data

  io.o_rep.valid := m_buf.io.b_out(0).valid & m_buf.io.b_out(0).ctrl.get.end & io.b_next.read.valid
  io.o_rep.tag := m_buf.io.b_out(0).ctrl.get.addr.tag
  io.o_rep.index := m_buf.io.b_out(0).ctrl.get.addr.index
  io.o_rep.line := m_buf.io.b_out(0).ctrl.get.addr.line

  m_rthrough.io.i_flush := 0.U.asTypeOf(m_rthrough.io.i_flush)

  m_rthrough.io.b_in(0).valid := m_buf.io.b_out(0).valid & ~m_buf.io.b_out(0).ctrl.get.rep & ~m_buf.io.b_out(0).ctrl.get.cache & m_buf.io.b_out(0).ctrl.get.op.ra & io.b_next.read.valid
  m_rthrough.io.b_in(0).exec := m_buf.io.b_out(0).exec
  m_rthrough.io.b_in(0).data.get := io.b_next.read.data

  io.b_rthrough <> m_rthrough.io.b_out(0)

  // ------------------------------
  //             WRITE
  // ------------------------------
  if (!p.readOnly) {
    m_wthrough.get.io.i_flush := 0.U.asTypeOf(m_wthrough.get.io.i_flush)

    m_wthrough.get.io.b_in(0) <> io.b_wthrough.get
    m_wthrough.get.io.b_out(0).ready := m_buf.io.b_out(0).valid & m_buf.io.b_out(0).ctrl.get.op.wa & io.b_next.write.ready

    io.b_next.write.valid := m_buf.io.b_out(0).valid & m_buf.io.b_out(0).ctrl.get.op.wa & m_wthrough.get.io.b_out(0).valid
    io.b_next.write.exec := m_buf.io.b_out(0).exec
    io.b_next.write.data := m_wthrough.get.io.b_out(0).data.get

  } else {
    io.b_next.write.valid := false.B
    io.b_next.write.exec := DontCare
    io.b_next.write.data := DontCare
  }

  // ******************************
  //           SIMULATION
  // ******************************
  if (p.isSim) {
    dontTouch(io.b_write)

    // ------------------------------
    //              T4M
    // ------------------------------
    dontTouch(m_buf.io.b_out(0).ctrl.get.t4m.get)
  }
}

object Next extends App {
  _root_.circt.stage.ChiselStage.emitSystemVerilog(
    new Next(CornConfig.Default),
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