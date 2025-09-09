package com.example.protocols.daolama

import com.example.service.ConversionServiceStub
import com.example.utils.ObjectMappers
import com.example.utils.http.AsyncHttpClient
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import org.ton.java.address.Address
import org.ton.java.cell.Cell
import org.ton.java.cell.CellBuilder
import org.ton.java.cell.CellSlice
import org.ton.java.tonlib.Tonlib
import org.ton.java.tonlib.types.TvmStackEntryNumber
import org.ton.java.tonlib.types.TvmStackEntrySlice
import org.ton.java.utils.Utils
import java.util.ArrayDeque

class DAOLamaService(
    private val httpClient: AsyncHttpClient,
    private val tonlib: Tonlib,
    private val conversionService: ConversionServiceStub,
) {

    suspend fun getPools(): Map<String, String> {
        return mapOf<String, String>(
            "EQCkeTvOSTBwBtP06X2BX7THj_dlX67PhgYRGuKfjWtB9FVb" to "native",
        )
    }

    suspend fun getPoolData(poolAddress: String): DAOLamaPoolData {
        val stateRes = tonlib.getAccountState(Address.of(poolAddress))
        require(stateRes.type == "FullAccountState")
        val data = CellSlice.beginParse(Cell.fromBocBase64(stateRes.account_state.data))
        data.skipRefs(1)
        val config = CellSlice.beginParse(data.loadRef())
        config.skipCoins()
        val feeRate = config.loadUint(16).toDouble() / 1000.0

        val res = tonlib.runMethod(
            Address.of(poolAddress),
            "get_pool_data",
        )
        require(res.exit_code == 0L)
        val freeBalance = (res.stack[1] as TvmStackEntryNumber).number.toString(10)
        val lockedBalance = (res.stack[2] as TvmStackEntryNumber).number.toString(10)
        val lpTokenSupply = (res.stack[3] as TvmStackEntryNumber).number.toString(10)

        return DAOLamaPoolData(
            address = poolAddress,
            freeBalance = freeBalance,
            lockedBalance = lockedBalance,
            lpTokenSupply = lpTokenSupply,
            feeRate = feeRate,
        )
    }

    suspend fun getUserPositions(userAddress: String): List<Pair<String, Double>> {
        val response = httpClient.get(
            "https://indexer.swap.coffee/v1/accounts/${userAddress}/balance"
        ).body()
        val jettonMaster = ObjectMappers.SNAKE_CASE.readValue(response, JettonsList::class.java)
        val poolMap = getPools()
        return jettonMaster.jettons.filter {
            poolMap.containsKey(it.masterAddress)
        }.map {
            it.masterAddress to
                    conversionService.getUsdAmount(
                        Address.of(it.masterAddress).toBounceable(), it.value.toDouble()
                    )
        }
    }

    suspend fun getUserPosition(poolAddress: String, userAddress: String): Pair<String, String> {
        var res = tonlib.runMethod(
            Address.of(poolAddress),
            "get_wallet_address",
            ArrayDeque<String?>().apply {
                add(
                    "[[slice, ${
                        Utils.bytesToHex(
                            CellBuilder.beginCell().storeAddress(Address.of(userAddress)).endCell().toBoc()
                        )
                    }]]"
                )
            }
        )
        require(res.exit_code == 0L)
        val cs = CellSlice.beginParse(Cell.fromBocBase64((res.stack[0] as TvmStackEntrySlice).slice.bytes))
        val jettonWallet = cs.loadAddress()
        try {
            res = tonlib.runMethod(
                jettonWallet,
                "get_wallet_data"
            )
            require(res.exit_code == 0L)
            return jettonWallet.toBounceable() to (res.stack[0] as TvmStackEntryNumber).number.toString()
        } catch (t: Throwable) {
            return "0" to "0"
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class JettonsList(
        val jettons: List<Jettons>
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    private data class Jettons(
        val masterAddress: String,
        val value: String,
    )

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class DAOLamaPoolData(
        val address: String,
        val lockedBalance: String,
        val freeBalance: String,
        val lpTokenSupply: String,
        val feeRate: Double
    )

}