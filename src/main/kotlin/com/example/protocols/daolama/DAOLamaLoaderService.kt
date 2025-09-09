package com.example.protocols.daolama

import com.example.dto.db.LiquidityPool
import com.example.dto.yield.YieldPoolFieldsDAOLama
import com.example.dto.yield.YieldProtocols
import com.example.dto.yield.YieldTradingStatistics
import com.example.loader.LoadedData
import com.example.loader.LoaderService
import com.example.repository.PoolsRepository
import com.example.service.ConversionServiceStub
import com.example.service.YieldBoostsService
import com.example.service.YieldTradingStatisticsService
import com.example.utils.ObjectMappers
import com.example.utils.http.AsyncHttpClient
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import ru.tinkoff.kora.common.Component
import java.util.concurrent.TimeUnit


@Component
class DAOLamaLoaderService(
    private val yieldBoostsService: YieldBoostsService,
    private val yieldTradingStatisticsService: YieldTradingStatisticsService,
    private val httpClient: AsyncHttpClient,
    private val repository: PoolsRepository,
    private val conversionService: ConversionServiceStub,
    private val daolamaService: DAOLamaService
) : LoaderService {

    companion object {
        private const val DAOLAMA = "daolama"
    }


    override val workerName: String = "daolama"

    override val workFrequencyMillis: Long = TimeUnit.MINUTES.toMillis(10)

    override suspend fun doWork() {
        val knownPools = repository.selectLiquidityPoolsByProtocol(DAOLAMA).associateBy { it.poolAddress }
        val pools = daolamaService.getPools()

        createNewPools(pools, knownPools)

        yieldTradingStatisticsService.saveData(calculatePoolsStat(pools))
        yieldBoostsService.saveData(emptyList()) // DAOLama doesn't have traditional boosts
    }

    private suspend fun createNewPools(pools: Map<String, String>, knownPools: Map<String, LiquidityPool>): Int {
        var created = 0
        for (poolItem in pools.entries) {
            if (knownPools.containsKey(poolItem.key)) {
                continue;
            }
            val poolData = YieldPoolFieldsDAOLama(
                asset = poolItem.value
            )
            val pool = LiquidityPool(
                YieldProtocols.DAOLAMA,
                poolItem.key,
                0,
                Long.MAX_VALUE,
                ObjectMappers.DEFAULT.writeValueAsString(poolData)
            )
            repository.insertLiquidityPool(pool)
            created++
        }
        return created;
    }

    private suspend fun calculatePoolsStat(pools: Map<String, String>): List<LoadedData<YieldTradingStatistics>> {
        val borrowRate = getBorrowRate()

        return pools.entries.map {
            val poolData = daolamaService.getPoolData(it.key)

            // Calculate TVL
            val lockedBalance = poolData.lockedBalance.toBigIntegerOrNull()?.toDouble() ?: 0.0
            val freeBalance = poolData.freeBalance.toBigIntegerOrNull()?.toDouble() ?: 0.0
            val totalBalance = lockedBalance + freeBalance

            // Convert to USD using the asset ID
            val assetId = it.value
            val tvlUsd = conversionService.getUsdAmount(assetId, totalBalance)

            // Calculate supplyApr
            val utilization = lockedBalance / totalBalance
            val supplyRate = borrowRate * utilization * (1.0 - poolData.feeRate)
            val supplyApr = supplyRate * 365

            val statistics = YieldTradingStatistics(
                apr = supplyApr,
                boostApr = 0.0, // DAOLama doesn't have traditional boosts
                lpApr = supplyApr,
                volumeUsd = 0.0, // Volume tracking would require blockchain parsing
                feesUsd = 0.0,   // Fee tracking would require blockchain parsing
                tvlUsd = tvlUsd
            )

            LoadedData(it.key, statistics, true)
        }
    }

    private suspend fun getBorrowRate(): Double {
        val borrowRate = ObjectMappers.DEFAULT.readValue(
            httpClient.get("https://api.daolama.co/api/v1/analytics/borrowed/rate").body(),
            BorrowRateResponse::class.java
        )
        return borrowRate.value
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class BorrowRateResponse(
        val value: Double,
    )
}