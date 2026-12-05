package com.hespeed.speedometer.data.db

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface TripDao {

    @Insert
    suspend fun insertTrip(trip: Trip): Long

    @Insert
    suspend fun insertRoutePoints(points: List<RoutePoint>)

    @Query("SELECT * FROM trips ORDER BY startTime DESC")
    fun observeTrips(): Flow<List<Trip>>

    @Query("SELECT * FROM trips WHERE id = :tripId")
    suspend fun getTrip(tripId: Long): Trip?

    @Query("SELECT * FROM route_points WHERE tripId = :tripId ORDER BY timestamp ASC")
    suspend fun getRoutePoints(tripId: Long): List<RoutePoint>

    @Delete
    suspend fun deleteTrip(trip: Trip)

    @Query("DELETE FROM trips WHERE id IN (:ids)")
    suspend fun deleteTripsByIds(ids: List<Long>)

    @Query("DELETE FROM route_points WHERE tripId IN (:ids)")
    suspend fun deleteRoutePointsForTrips(ids: List<Long>)
}
