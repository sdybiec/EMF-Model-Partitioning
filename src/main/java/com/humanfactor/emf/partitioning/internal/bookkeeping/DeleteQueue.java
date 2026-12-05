/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.internal.bookkeeping;

import java.util.Collection;

import org.eclipse.emf.common.notify.NotificationChain;

import org.eclipse.emf.common.util.EList;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;

import org.eclipse.emf.ecore.impl.MinimalEObjectImpl;

import org.eclipse.emf.ecore.util.EObjectContainmentEList;
import org.eclipse.emf.ecore.util.InternalEList;

/**
 * <!-- begin-user-doc -->
 * A representation of the model object '<em><b>Delete Queue</b></em>'.
 * <!-- end-user-doc -->
 *
 * <p>
 * The following features are supported:
 * </p>
 * <ul>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.DeleteQueue#getDeletes <em>Deletes</em>}</li>
 * </ul>
 *
 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getDeleteQueue()
 * @model kind="class"
 * @generated
 */
public class DeleteQueue extends MinimalEObjectImpl.Container implements EObject {
	/**
	 * The cached value of the '{@link #getDeletes() <em>Deletes</em>}' containment reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getDeletes()
	 * @generated
	 * @ordered
	 */
	protected EList<QueuedDelete> deletes;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	protected DeleteQueue() {
		super();
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	protected EClass eStaticClass() {
		return BookkeepingPackage.Literals.DELETE_QUEUE;
	}

	/**
	 * Returns the value of the '<em><b>Deletes</b></em>' containment reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.internal.bookkeeping.QueuedDelete}.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Deletes</em>' containment reference list.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getDeleteQueue_Deletes()
	 * @model containment="true"
	 * @generated
	 */
	public EList<QueuedDelete> getDeletes() {
		if (deletes == null) {
			deletes = new EObjectContainmentEList<QueuedDelete>(QueuedDelete.class, this, BookkeepingPackage.DELETE_QUEUE__DELETES);
		}
		return deletes;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public NotificationChain eInverseRemove(InternalEObject otherEnd, int featureID, NotificationChain msgs) {
		switch (featureID) {
			case BookkeepingPackage.DELETE_QUEUE__DELETES:
				return ((InternalEList<?>)getDeletes()).basicRemove(otherEnd, msgs);
		}
		return super.eInverseRemove(otherEnd, featureID, msgs);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public Object eGet(int featureID, boolean resolve, boolean coreType) {
		switch (featureID) {
			case BookkeepingPackage.DELETE_QUEUE__DELETES:
				return getDeletes();
		}
		return super.eGet(featureID, resolve, coreType);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@SuppressWarnings("unchecked")
	@Override
	public void eSet(int featureID, Object newValue) {
		switch (featureID) {
			case BookkeepingPackage.DELETE_QUEUE__DELETES:
				getDeletes().clear();
				getDeletes().addAll((Collection<? extends QueuedDelete>)newValue);
				return;
		}
		super.eSet(featureID, newValue);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public void eUnset(int featureID) {
		switch (featureID) {
			case BookkeepingPackage.DELETE_QUEUE__DELETES:
				getDeletes().clear();
				return;
		}
		super.eUnset(featureID);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public boolean eIsSet(int featureID) {
		switch (featureID) {
			case BookkeepingPackage.DELETE_QUEUE__DELETES:
				return deletes != null && !deletes.isEmpty();
		}
		return super.eIsSet(featureID);
	}

} // DeleteQueue
