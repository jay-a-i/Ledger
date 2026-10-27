from fastapi import APIRouter
from .endpoints.v1 import accountAPI, userAPI

api_router = APIRouter()

api_router.include_router(userAPI.router, prefix="/auth", tags=["Authentication"])
api_router.include_router(accountAPI.router, prefix="/accounts", tags=["Accounts and ledger"])
