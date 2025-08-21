/*
 * File: params.scala                                                          *
 * Created Date: 2023-02-25 04:11:31 pm                                        *
 * Author: Mathieu Escouteloup                                                 *
 * -----                                                                       *
 * Last Modified: 2025-08-20 03:53:44 pm                                       *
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
  //            GENERIC
  // ------------------------------
  def pGen: GenParams = pPrevBus(0).pGen

  // ------------------------------
  //             GLOBAL
  // ------------------------------
  def nAddrBit: Int = pPrevBus(0).nAddrBit
  def readOnly: Boolean = pPrevBus(0).readOnly
  def useRsv: Boolean = pPrevBus(0).useAmo
  def useAmo: Boolean = pPrevBus(0).useAmo
  def nOpBit: Int = pPrevBus(0).nOpBit
  def nCbo: Int = 0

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
    pGen = pGen,
    
    nAddrBit = pPrevBus(0).nAddrBit,
    readOnly = pPrevBus(0).readOnly,
    useAmo = false,
    nDataByte = pPrevBus(0).nDataByte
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
      pGen = new GenConfig(
        isSim = true,
        
        nHart = 1
      ),

      nAddrBit = 32,
      readOnly = false,
      useAmo = false,
      nDataByte = 4
    )),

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

    pAbs: CornAbs
  ): CornConfig = new CornConfig(
    pPrevBus = pPrevBus,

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