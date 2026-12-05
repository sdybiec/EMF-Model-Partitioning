/**
 * SPDX-License-Identifier: EPL-2.0
 */
package com.humanfactor.emf.partitioning.internal.bookkeeping;

import java.util.Collection;

import org.eclipse.emf.common.notify.Notification;
import org.eclipse.emf.common.notify.NotificationChain;

import org.eclipse.emf.common.util.EList;

import org.eclipse.emf.ecore.EClass;
import org.eclipse.emf.ecore.EObject;
import org.eclipse.emf.ecore.InternalEObject;

import org.eclipse.emf.ecore.impl.ENotificationImpl;
import org.eclipse.emf.ecore.impl.MinimalEObjectImpl;

import org.eclipse.emf.ecore.util.EObjectWithInverseResolvingEList;
import org.eclipse.emf.ecore.util.InternalEList;

/**
 * <!-- begin-user-doc -->
 * A representation of the model object '<em><b>Model</b></em>'.
 * <!-- end-user-doc -->
 *
 * <p>
 * The following features are supported:
 * </p>
 * <ul>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getId <em>Id</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getRoot <em>Root</em>}</li>
 *   <li>{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getPartitions <em>Partitions</em>}</li>
 * </ul>
 *
 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getModel()
 * @model kind="class"
 * @generated
 */
public class Model extends MinimalEObjectImpl.Container implements EObject {
	/**
	 * The default value of the '{@link #getId() <em>Id</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getId()
	 * @generated
	 * @ordered
	 */
	protected static final String ID_EDEFAULT = null;

	/**
	 * The cached value of the '{@link #getId() <em>Id</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getId()
	 * @generated
	 * @ordered
	 */
	protected String id = ID_EDEFAULT;

	/**
	 * The cached value of the '{@link #getRoot() <em>Root</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getRoot()
	 * @generated
	 * @ordered
	 */
	protected PartitionRecord root;

	/**
	 * The cached value of the '{@link #getPartitions() <em>Partitions</em>}' reference list.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @see #getPartitions()
	 * @generated
	 * @ordered
	 */
	protected EList<PartitionRecord> partitions;

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	protected Model() {
		super();
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	protected EClass eStaticClass() {
		return BookkeepingPackage.Literals.MODEL;
	}

	/**
	 * Returns the value of the '<em><b>Id</b></em>' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Id</em>' attribute.
	 * @see #setId(String)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getModel_Id()
	 * @model id="true" required="true"
	 * @generated
	 */
	public String getId() {
		return id;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getId <em>Id</em>}' attribute.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newId the new value of the '<em>Id</em>' attribute.
	 * @see #getId()
	 * @generated
	 */
	public void setId(String newId) {
		String oldId = id;
		id = newId;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.MODEL__ID, oldId, id));
	}

	/**
	 * Returns the value of the '<em><b>Root</b></em>' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Root</em>' reference.
	 * @see #setRoot(PartitionRecord)
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getModel_Root()
	 * @model
	 * @generated
	 */
	public PartitionRecord getRoot() {
		if (root != null && root.eIsProxy()) {
			InternalEObject oldRoot = root;
			root = (PartitionRecord)eResolveProxy(oldRoot);
			if (root != oldRoot) {
				if (eNotificationRequired())
					eNotify(new ENotificationImpl(this, Notification.RESOLVE, BookkeepingPackage.MODEL__ROOT, oldRoot, root));
			}
		}
		return root;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	public PartitionRecord basicGetRoot() {
		return root;
	}

	/**
	 * Sets the value of the '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.Model#getRoot <em>Root</em>}' reference.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @param newRoot the new value of the '<em>Root</em>' reference.
	 * @see #getRoot()
	 * @generated
	 */
	public void setRoot(PartitionRecord newRoot) {
		PartitionRecord oldRoot = root;
		root = newRoot;
		if (eNotificationRequired())
			eNotify(new ENotificationImpl(this, Notification.SET, BookkeepingPackage.MODEL__ROOT, oldRoot, root));
	}

	/**
	 * Returns the value of the '<em><b>Partitions</b></em>' reference list.
	 * The list contents are of type {@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord}.
	 * It is bidirectional and its opposite is '{@link com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getModel <em>Model</em>}'.
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @return the value of the '<em>Partitions</em>' reference list.
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.BookkeepingPackage#getModel_Partitions()
	 * @see com.humanfactor.emf.partitioning.internal.bookkeeping.PartitionRecord#getModel
	 * @model opposite="model"
	 * @generated
	 */
	public EList<PartitionRecord> getPartitions() {
		if (partitions == null) {
			partitions = new EObjectWithInverseResolvingEList<PartitionRecord>(PartitionRecord.class, this, BookkeepingPackage.MODEL__PARTITIONS, BookkeepingPackage.PARTITION_RECORD__MODEL);
		}
		return partitions;
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@SuppressWarnings("unchecked")
	@Override
	public NotificationChain eInverseAdd(InternalEObject otherEnd, int featureID, NotificationChain msgs) {
		switch (featureID) {
			case BookkeepingPackage.MODEL__PARTITIONS:
				return ((InternalEList<InternalEObject>)(InternalEList<?>)getPartitions()).basicAdd(otherEnd, msgs);
		}
		return super.eInverseAdd(otherEnd, featureID, msgs);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public NotificationChain eInverseRemove(InternalEObject otherEnd, int featureID, NotificationChain msgs) {
		switch (featureID) {
			case BookkeepingPackage.MODEL__PARTITIONS:
				return ((InternalEList<?>)getPartitions()).basicRemove(otherEnd, msgs);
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
			case BookkeepingPackage.MODEL__ID:
				return getId();
			case BookkeepingPackage.MODEL__ROOT:
				if (resolve) return getRoot();
				return basicGetRoot();
			case BookkeepingPackage.MODEL__PARTITIONS:
				return getPartitions();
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
			case BookkeepingPackage.MODEL__ID:
				setId((String)newValue);
				return;
			case BookkeepingPackage.MODEL__ROOT:
				setRoot((PartitionRecord)newValue);
				return;
			case BookkeepingPackage.MODEL__PARTITIONS:
				getPartitions().clear();
				getPartitions().addAll((Collection<? extends PartitionRecord>)newValue);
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
			case BookkeepingPackage.MODEL__ID:
				setId(ID_EDEFAULT);
				return;
			case BookkeepingPackage.MODEL__ROOT:
				setRoot((PartitionRecord)null);
				return;
			case BookkeepingPackage.MODEL__PARTITIONS:
				getPartitions().clear();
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
			case BookkeepingPackage.MODEL__ID:
				return ID_EDEFAULT == null ? id != null : !ID_EDEFAULT.equals(id);
			case BookkeepingPackage.MODEL__ROOT:
				return root != null;
			case BookkeepingPackage.MODEL__PARTITIONS:
				return partitions != null && !partitions.isEmpty();
		}
		return super.eIsSet(featureID);
	}

	/**
	 * <!-- begin-user-doc -->
	 * <!-- end-user-doc -->
	 * @generated
	 */
	@Override
	public String toString() {
		if (eIsProxy()) return super.toString();

		StringBuilder result = new StringBuilder(super.toString());
		result.append(" (id: ");
		result.append(id);
		result.append(')');
		return result.toString();
	}

} // Model
