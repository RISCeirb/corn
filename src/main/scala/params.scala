/*
 * File: params.scala                                                          *
 * Created Date: 2023-02-25 04:11:31 pm                                        *
 * Author: Mathieu Escouteloup                                                 *
 * -----                                                                       *
 * Last Modified: 2025-08-19 09:18:18 am                                       *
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

import herd.common.core._
import herd.common.gen._
import herd.common.mem.milk._


// ******************************
//           PARAMETERS
// ******************************
trait CornParams extends CacheParams {
  def name: String = "Corn"

  // ------------------------------
  //        PREVIOUS MEMORY
  // ------------------------------
  def pPrevBus: Array[MilkParams]
  def nPrevMax: Int = 1

  // ------------------------------
  //             GLOBAL
  // ------------------------------
  def isSim: Boolean

  def nHart: Int = pPrevBus(0).nHart
  def nAddrBit: Int = pPrevBus(0).nAddrBit
  def readOnly: Boolean = pPrevBus(0).readOnly
  def useRsv: Boolean = pPrevBus(0).useAmo
  def useAmo: Boolean = pPrevBus(0).useAmo
  def nOpBit: Int = pPrevBus(0).nOpBit
  def nCbo: Int = 0

  // ------------------------------
  //            GENERIC
  // ------------------------------
  def useHw: Boolean = pPrevBus(0).useHw
  def usePlow: Boolean = pPrevBus(0).usePlow
  def hasPlowExec: Boolean = pPrevBus(0).hasPlowExec
  def hasPlowHard: String = pPrevBus(0).hasPlowHard
  def usePlowRnd: Boolean = pPrevBus(0).usePlowRnd

  // ------------------------------
  //           CONTROLLER
  // ------------------------------
  def useFsmReg: Boolean
  def nNextBufferDepth: Int
  def nThroughBufferDepth: Int

  // ------------------------------
  //           PREFETCHER
  // ------------------------------
  def usePftch: Boolean = false
  def nPftchLine: Int = 0
  
  // ------------------------------
  //             CACHE
  // ------------------------------ 
  def slctPolicy: String
  def nData: Int
  def nDataByte: Int = pPrevBus(0).nDataByte
  def nLine: Int
  def nSet: Int

  // ------------------------------
  //          NEXT MEMORY
  // ------------------------------
  def pNextBus: MilkParams = new MilkConfig(
    isSim = pPrevBus(0).isSim,
    
    readOnly = pPrevBus(0).readOnly,
    nHart = pPrevBus(0).nHart,
    nAddrBit = pPrevBus(0).nAddrBit,
    useAmo = false,
    nDataByte = pPrevBus(0).nDataByte,

    useHw = pPrevBus(0).useHw,
    usePlow = pPrevBus(0).usePlow,
    hasPlowExec = pPrevBus(0).hasPlowExec,
    hasPlowHard = pPrevBus(0).hasPlowHard,
    usePlowRnd = pPrevBus(0).usePlowRnd
  )
}

// ******************************
//             CONFIG
// ******************************
case class CornConfig (
  // ------------------------------
  //        PREVIOUS MEMORY
  // ------------------------------
  pPrevBus: Array[MilkParams], 

  // ------------------------------
  //            GLOBAL
  // ------------------------------
  isSim: Boolean,

  // ------------------------------
  //          CONTROLLER
  // ------------------------------
  useFsmReg: Boolean,
  nNextBufferDepth: Int,
  nThroughBufferDepth: Int,

  // ------------------------------
  //             CACHE
  // ------------------------------ 
  slctPolicy: String,
  nData: Int,
  nLine: Int,
  nSet: Int
) extends CornParams

case class CornAbs (
  // ------------------------------
  //          CONTROLLER
  // ------------------------------
  useFsmReg: Boolean,
  nNextBufferDepth: Int,
  nThroughBufferDepth: Int,

  // ------------------------------
  //             CACHE
  // ------------------------------ 
  slctPolicy: String,
  nData: Int,
  nLine: Int,
  nSet: Int
) extends CacheAbs {
  def name: String = "Corn"
}

// ******************************
//             OBJECT
// ******************************
object CornConfig {
  def apply(
    // ------------------------------
    //        PREVIOUS MEMORY
    // ------------------------------
    pPrevBus: Array[MilkParams] = Array(new MilkConfig(
      isSim = true,

      readOnly = false,
      nHart = 1,
      nAddrBit = 32,
      useAmo = false,
      nDataByte = 4,

      useHw = false,
      usePlow = false,
      hasPlowExec = false,
      hasPlowHard = "",
      usePlowRnd = false
    )),

    // ------------------------------
    //            GLOBAL
    // ------------------------------
    isSim: Boolean = true,

    // ------------------------------
    //          CONTROLLER
    // ------------------------------
    useFsmReg: Boolean = false,
    nNextBufferDepth: Int = 4,
    nThroughBufferDepth: Int = 2,

    // ------------------------------
    //             CACHE
    // ------------------------------ 
    slctPolicy: String = "BitPLRU",
    nData: Int = 4,
    nLine: Int = 4,
    nSet: Int = 4
  ): CornConfig = new CornConfig(
    pPrevBus = pPrevBus,

    isSim = isSim,

    useFsmReg = useFsmReg,
    nNextBufferDepth = nNextBufferDepth,
    nThroughBufferDepth = nThroughBufferDepth,

    slctPolicy = slctPolicy,
    nData = nData,
    nLine = nLine,
    nSet = nSet
  )

  def apply(
    pPrevBus: Array[MilkParams], 

    isSim: Boolean,

    pAbs: CornAbs
  ): CornConfig = new CornConfig(
    pPrevBus = pPrevBus,

    isSim = isSim,

    useFsmReg = pAbs.useFsmReg,
    nNextBufferDepth = pAbs.nNextBufferDepth,
    nThroughBufferDepth = pAbs.nThroughBufferDepth,

    slctPolicy = pAbs.slctPolicy,
    nData = pAbs.nData,
    nLine = pAbs.nLine,
    nSet = pAbs.nSet
  )

  def Default: CornParams = CornConfig()
}