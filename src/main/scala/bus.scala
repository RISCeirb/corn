/*
 * File: bus.scala                                                             *
 * Created Date: 2023-02-25 04:11:31 pm                                        *
 * Author: Mathieu Escouteloup                                                 *
 * -----                                                                       *
 * Last Modified: 2025-08-28 09:16:17 pm                                       *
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

import herd.common.core.{T4mBus}
import herd.common.gen._
import herd.common.mem.milk._


class AddrBus(p: CornParams) extends Bundle {
  val tag = UInt(p.nTagBit.W)
  val index = UInt(p.nIndexBit.W)
  val dslct = UInt(p.nDSlctBit.W)
  val doffset = UInt(p.nDOffsetBit.W)
  val line = UInt(log2Ceil(p.nLine).W)
}

class OpBus(p: CornParams) extends Bundle {
  val op = UInt(p.nOpBit.W)
  val amo = if (p.useAmo) Some(UInt(AMO.NBIT.W)) else None
  val rsv = if (p.useRsv) Some(Bool()) else None
  val size = UInt(SIZE.NBIT.W)
  val mask = UInt(p.nDataByte.W)

  def ro: Bool = {
    if (p.useRsv) {
      return (op === OP.R) | (op === OP.LR)
    } else {
      return (op === 0.B)
    }
  }
  def wo: Bool = {
    if (p.useRsv) {
      return (op === OP.W)
    } else {
      return (op === 1.B)
    }
  }
  def a: Bool = {
    if (p.useRsv) {
      if (p.useAmo) {
        return ((op === OP.SC) & rsv.get) | (op === OP.AMO)
      } else {
        return ((op === OP.SC) & rsv.get)
      }
    } else {
      if (p.useAmo) {
        return (op === OP.AMO)
      } else {
        return false.B
      }
    }
  }
  def sc: Bool = {
    if (p.useRsv) {
      return (op === OP.SC)
    } else {
      return false.B
    }
  }
  def ra: Bool = this.ro | this.a | this.sc
  def wa: Bool = this.wo | this.a
}

// ******************************
//             CACHE
// ******************************
class LineBus(p: CornParams) extends Bundle {
  val valid = Bool()
  val tag = UInt(p.nTagBit.W) 
}

class AccessIO(p: CornParams) extends Bundle {
  val valid = Input(Bool())
  val addr = Input(new AddrBus(p))

  val ready = Output(Bool())
  val hit = Output(Bool())
  val line = Output(UInt(log2Ceil(p.nLine).W))
}

class ReadIO(p: CornParams) extends Bundle {
  val valid = Input(Bool())
  val addr = Input(new AddrBus(p))
  val mask = Input(UInt(p.nDataByte.W))

  val ready = Output(Bool())
  val data = Output(UInt(p.nDataBit.W))
}

class WriteIO(p: CornParams) extends Bundle {
  val valid = Input(Bool())
  val addr = Input(new AddrBus(p))
  val mask = Input(UInt(p.nDataByte.W))
  val data = Input(UInt(p.nDataBit.W))

  val ready = Output(Bool())
}

class EndBus(p: CornParams) extends Bundle {
  val valid = Bool()
  val tag = UInt(p.nTagBit.W)
  val index = UInt(p.nIndexBit.W)
  val line = UInt(log2Ceil(p.nLine).W)
}

// ******************************
//            RESERVE
// ******************************
class ReserveBus(p: CornParams) extends Bundle {
  val valid = Bool()
  val size = UInt(SIZE.NBIT.W)
  val addr = UInt(p.nAddrBit.W)
}

// ******************************
//            CONTROL
// ******************************
class PrevCtrlBus(p: CornParams) extends Bundle {
  val cache = Bool()
  val addr = new AddrBus(p)
  val op = new OpBus(p)

  val t4m = if (p.isSim) Some(new T4mBus(p.nAddrBit, p.nOpBit)) else None
}

class NextCtrlBus(p: CornParams) extends Bundle {
  val cache = Bool()
  val addr = new AddrBus(p)
  val op = new OpBus(p)
  val rep = Bool()
  val end = Bool()

  val t4m = if (p.isSim) Some(new T4mBus(p.nAddrBit, p.nOpBit)) else None
}

// ******************************
//           SIMULATION
// ******************************
class CacheSimBus (p: CornParams) extends Bundle {
  val valid = Vec(p.nSet, Vec(p.nLine, Bool()))
  val addr = Vec(p.nSet, Vec(p.nLine, UInt(p.nAddrBit.W)))
  val tag = Vec(p.nSet, Vec(p.nLine, UInt(p.nTagBit.W)))
  val line = Vec(p.nSet, Vec(p.nLine, UInt((p.nLineByte * 8).W)))
}