package com.example.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow

@Dao
interface CartDao {
    @Query("SELECT * FROM cart_items ORDER BY addedAt ASC")
    fun observeCart(): Flow<List<CartItemEntity>>

    @Query("SELECT * FROM cart_items WHERE itemId = :itemId LIMIT 1")
    suspend fun getItem(itemId: String): CartItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(item: CartItemEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(items: List<CartItemEntity>)

    @Query("UPDATE cart_items SET isChecked = :checked WHERE itemId = :itemId")
    suspend fun setChecked(itemId: String, checked: Boolean)

    @Query("DELETE FROM cart_items WHERE itemId = :itemId")
    suspend fun deleteById(itemId: String)

    @Query("DELETE FROM cart_items")
    suspend fun clearAll()
}

@Dao
interface PartyPlanDao {
    @Query("SELECT * FROM party_plans ORDER BY updatedAt DESC")
    fun observePlans(): Flow<List<PartyPlanEntity>>

    @Query("SELECT * FROM party_plans WHERE isActive = 1 LIMIT 1")
    fun observeActivePlan(): Flow<PartyPlanEntity?>

    @Query("SELECT * FROM party_plans WHERE isActive = 1 LIMIT 1")
    suspend fun getActivePlan(): PartyPlanEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(plan: PartyPlanEntity): Long

    @Query("UPDATE party_plans SET isActive = 0")
    suspend fun deactivateAll()

    @Query("UPDATE party_plans SET isActive = 1, updatedAt = :now WHERE id = :planId")
    suspend fun markActive(planId: Long, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM party_plans WHERE id = :planId")
    suspend fun deleteById(planId: Long)
}

@Dao
interface AgentMessageDao {
    @Query("SELECT * FROM agent_messages ORDER BY id ASC")
    fun observeMessages(): Flow<List<AgentMessageEntity>>

    @Query("SELECT COUNT(*) FROM agent_messages")
    suspend fun count(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(message: AgentMessageEntity): Long

    @Query("DELETE FROM agent_messages")
    suspend fun clearAll()
}

@Database(
    entities = [CartItemEntity::class, PartyPlanEntity::class, AgentMessageEntity::class],
    version = 1,
    exportSchema = false,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun cartDao(): CartDao
    abstract fun partyPlanDao(): PartyPlanDao
    abstract fun agentMessageDao(): AgentMessageDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "confetti_party_db",
                ).build().also { INSTANCE = it }
            }
        }
    }
}

class PartyRepository(private val db: AppDatabase) {
    val cartFlow: Flow<List<CartItemEntity>> = db.cartDao().observeCart()
    val plansFlow: Flow<List<PartyPlanEntity>> = db.partyPlanDao().observePlans()
    val activePlanFlow: Flow<PartyPlanEntity?> = db.partyPlanDao().observeActivePlan()
    val messagesFlow: Flow<List<AgentMessageEntity>> = db.agentMessageDao().observeMessages()

    suspend fun setCartQuantity(itemId: String, quantity: Int) {
        if (quantity <= 0) {
            db.cartDao().deleteById(itemId)
        } else {
            val existing = db.cartDao().getItem(itemId)
            db.cartDao().upsert(
                CartItemEntity(
                    itemId = itemId,
                    quantity = quantity,
                    isChecked = existing?.isChecked ?: false,
                    addedAt = existing?.addedAt ?: System.currentTimeMillis(),
                )
            )
        }
    }

    suspend fun incrementCartItem(itemId: String, delta: Int) {
        val current = db.cartDao().getItem(itemId)?.quantity ?: 0
        setCartQuantity(itemId, current + delta)
    }

    suspend fun toggleCartChecked(itemId: String, checked: Boolean) {
        db.cartDao().setChecked(itemId, checked)
    }

    suspend fun replaceCart(items: Map<String, Int>) {
        db.cartDao().clearAll()
        val now = System.currentTimeMillis()
        val entities = items.entries.mapIndexedNotNull { idx, (id, qty) ->
            if (qty > 0 && SampleCatalog.getById(id) != null) {
                CartItemEntity(itemId = id, quantity = qty, isChecked = false, addedAt = now + idx)
            } else null
        }
        if (entities.isNotEmpty()) {
            db.cartDao().upsertAll(entities)
        }
    }

    suspend fun addBatchToCart(items: Map<String, Int>) {
        val now = System.currentTimeMillis()
        items.entries.forEachIndexed { idx, (id, qty) ->
            if (qty > 0 && SampleCatalog.getById(id) != null) {
                val existing = db.cartDao().getItem(id)
                db.cartDao().upsert(
                    CartItemEntity(
                        itemId = id,
                        quantity = (existing?.quantity ?: 0) + qty,
                        isChecked = existing?.isChecked ?: false,
                        addedAt = existing?.addedAt ?: (now + idx),
                    )
                )
            }
        }
    }

    suspend fun applySwap(oldItemId: String, newItemId: String, newQty: Int) {
        db.cartDao().deleteById(oldItemId)
        if (newQty > 0 && SampleCatalog.getById(newItemId) != null) {
            val existing = db.cartDao().getItem(newItemId)
            db.cartDao().upsert(
                CartItemEntity(
                    itemId = newItemId,
                    quantity = (existing?.quantity ?: 0) + newQty,
                    isChecked = false,
                    addedAt = System.currentTimeMillis(),
                )
            )
        }
    }

    suspend fun clearCart() {
        db.cartDao().clearAll()
    }

    suspend fun saveAndActivatePlan(plan: PartyPlanEntity): Long {
        db.partyPlanDao().deactivateAll()
        return db.partyPlanDao().insert(plan.copy(isActive = true, updatedAt = System.currentTimeMillis()))
    }

    suspend fun activatePlan(planId: Long) {
        db.partyPlanDao().deactivateAll()
        db.partyPlanDao().markActive(planId)
    }

    suspend fun deletePlan(planId: Long) {
        db.partyPlanDao().deleteById(planId)
    }

    suspend fun getActivePlan(): PartyPlanEntity? = db.partyPlanDao().getActivePlan()

    suspend fun addMessage(message: AgentMessageEntity): Long = db.agentMessageDao().insert(message)

    suspend fun resetConversation() {
        db.agentMessageDao().clearAll()
    }

    suspend fun seedDefaultsIfEmpty(welcomeBuilder: (PartyPlanEntity) -> AgentMessageEntity) {
        val active = db.partyPlanDao().getActivePlan()
        val plan = if (active == null) {
            val initial = PartyPlanEntity(
                title = "Summer Rooftop Soirée",
                themeId = PartyTheme.ROOFTOP_DINNER.id,
                guestCount = 12,
                budget = 165.0,
                dietaryCsv = DietaryTag.NON_ALCOHOLIC.name,
                isActive = true,
            )
            val id = db.partyPlanDao().insert(initial)
            initial.copy(id = id)
        } else {
            active
        }

        if (db.agentMessageDao().count() == 0) {
            db.agentMessageDao().insert(welcomeBuilder(plan))
        }
    }
}
