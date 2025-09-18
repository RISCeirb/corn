/*
 * File: corn.scala                                                            *
 * Created Date: 2023-02-25 04:11:31 pm                                        *
 * Author: Mathieu Escouteloup                                                 *
 * -----                                                                       *
 * Last Modified: 2025-09-12 04:49:48 pm                                       *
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

import herd.common.core.{Cache => Module}
import herd.common.gen._
import herd.common.mem.milk._

class Corn(p: CornParams) extends Module(p) {
  val m_cache = Module(new Cache(p))
  val m_prev = Module(new Prev(p))
  val m_next = Module(new Next(p))

  // ******************************
  //              PREV
  // ******************************
//  m_prev.io.i_en := io.i_en
  for (h <- 0 until p.nHart) {
    m_prev.io.i_en(h) := true.B
  }
  m_prev.io.b_prev <> io.b_prev(0)
  m_prev.io.i_rep := m_next.io.o_rep.valid
  m_prev.io.b_rthrough <> m_next.io.b_rthrough

  // ******************************
  //              NEXT
  // ******************************
  m_next.io.b_in <> m_prev.io.b_next
  m_next.io.b_next <> io.b_next
  if (!p.readOnly) m_next.io.b_wthrough.get <> m_prev.io.b_wthrough.get

  // ******************************
  //             CACHE
  // ******************************
  m_cache.io.b_acc <> m_prev.io.b_acc
  m_cache.io.i_rep := m_next.io.o_rep
  m_cache.io.b_read <> m_prev.io.b_read
  if (!p.readOnly) {
    when (m_next.io.b_write.valid) {
      m_cache.io.b_write <> m_next.io.b_write
      m_prev.io.b_write.get.ready := false.B
    }.otherwise {
      m_cache.io.b_write <> m_prev.io.b_write.get
      m_next.io.b_write.ready := false.B
    }
  } else {
    m_cache.io.b_write <> m_next.io.b_write
  }

  // ******************************
  //              CBO
  // ******************************
  for (c <- 0 until p.nCbo) {
    io.b_cbo(c).ready := true.B
  }

  // ******************************
  //              HW
  // ******************************
  if (p.useHw) {
    for (h <- 0 until p.nHart) {
      io.b_hw.get(h).free := true.B
    }
  }

  // ******************************
  //              HPC
  // ******************************
  io.o_hpc := 0.U.asTypeOf(io.o_hpc)

  // ******************************
  //           SIMULATION
  // ******************************
  if (p.isSim) {
    for (s <- 0 until p.nSet) {
      for (l <- 0 until p.nLine) {
        io.o_sim.get.cache.vtag(s)(l) := m_cache.io.o_sim.get.valid(s)(l)
        io.o_sim.get.cache.vline(s)(l) := m_cache.io.o_sim.get.valid(s)(l)
        io.o_sim.get.cache.addr(s)(l) := m_cache.io.o_sim.get.addr(s)(l)
        io.o_sim.get.cache.tag(s)(l) := m_cache.io.o_sim.get.tag(s)(l)
        io.o_sim.get.cache.line(s)(l) := m_cache.io.o_sim.get.line(s)(l)
      }
    }

    dontTouch(io.o_sim.get)
  }
}

object Corn extends App {
  _root_.circt.stage.ChiselStage.emitSystemVerilog(
    new Corn(CornConfig.Default),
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