declare namespace User {
    interface Profile {
        avatar?: string
        name?: string
        description?: string
        uuid: string
      }

    interface UserQuota {
        tokenByDay: number
        tokenByMonth: number
        requestTimesByDay: number
        requestTimesByMonth: number
    }

    interface QuotaCost {
        freeTokenCost: {
            todayTokenCost: number
            monthTokenCost: number
        },
        freeRequestTimes: {
            todayRequestTimes: number
            monthRequestTimes: number
        },
        paidTokenCost: {
            todayTokenCost: number
            monthTokenCost: number
        },
        paidRequestTimes: {
            todayRequestTimes: number
            monthRequestTimes: number
        }
    }

    interface Config{
        secretKey?: string
        locale?: string
        userQuota: UserQuota
        quotaCost: QuotaCost
    }
}
